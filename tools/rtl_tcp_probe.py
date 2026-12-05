"""Development-only real RTL-SDR server for comparing USB block sizes.

Uses the official RTL-SDR DLL; not a replacement for a production rtl_tcp server.
Run: python tools/rtl_tcp_probe.py --dll PATH/rtlsdr.dll --block 32768
"""
import argparse
import ctypes as c
import os
import queue
import socket
import struct
import threading
import time
import math
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--dll', required=True, type=Path)
    parser.add_argument('--block', type=int, default=32768)
    parser.add_argument('--port', type=int, default=1234)
    args = parser.parse_args()
    if not 512 <= args.block <= 4 * 1024 * 1024 or args.block % 512:
        parser.error('block must be a multiple of 512 between 512 and 4194304')
    dll_dir = os.add_dll_directory(str(args.dll.resolve().parent))
    lib = c.CDLL(str(args.dll.resolve()))
    pointer = c.c_void_p
    callback_type = c.CFUNCTYPE(None, pointer, c.c_uint32, pointer)

    def bind(name, *types):
        fn = getattr(lib, 'rtlsdr_' + name)
        fn.argtypes = list(types)
        fn.restype = c.c_int
        return fn

    open_device = bind('open', c.POINTER(pointer), c.c_uint32)
    close_device = bind('close', pointer)
    reset = bind('reset_buffer', pointer)
    cancel = bind('cancel_async', pointer)
    read = bind('read_async', pointer, callback_type, pointer, c.c_uint32, c.c_uint32)
    tuner = bind('get_tuner_type', pointer)
    gains = bind('get_tuner_gains', pointer, c.POINTER(c.c_int))
    commands = {
        1: bind('set_center_freq', pointer, c.c_uint32),
        2: bind('set_sample_rate', pointer, c.c_uint32),
        3: bind('set_tuner_gain_mode', pointer, c.c_int),
        4: bind('set_tuner_gain', pointer, c.c_int),
        5: bind('set_freq_correction', pointer, c.c_int),
        7: bind('set_testmode', pointer, c.c_int),
        8: bind('set_agc_mode', pointer, c.c_int),
        9: bind('set_direct_sampling', pointer, c.c_int),
        10: bind('set_offset_tuning', pointer, c.c_int),
        14: bind('set_bias_tee', pointer, c.c_int),
    }
    device = pointer()
    if open_device(c.byref(device), 0) != 0:
        raise RuntimeError('Cannot open RTL-SDR device')
    try:
        commands[2](device, 2880000)
        commands[1](device, 105900000)
        with socket.socket() as listener:
            listener.bind(('0.0.0.0', args.port))
            listener.listen(1)
            print(f'Listening on {args.port}, USB block={args.block}', flush=True)
            while True:
                client, address = listener.accept()
                print(f'Client {address}', flush=True)
                with client:
                    client.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                    client.settimeout(1)
                    client.sendall(struct.pack('>4sII', b'RTL0', tuner(device), gains(device, None)))
                    stopped = threading.Event()
                    # Bound by time, not block count: changing the USB block size
                    # must not inadvertently shrink the network jitter allowance.
                    blocks = queue.Queue(maxsize=math.ceil(2880000 * 2 * .5 / args.block))
                    counters = {'received': 0, 'sent': 0, 'commands': 0, 'max_queue': 0,
                                'max_send_ms': 0, 'max_tune_ms': 0, 'tunes': 0}

                    def stop(reason):
                        if not stopped.is_set():
                            print(f'{time.monotonic():.3f} Stop: {reason}; {counters}', flush=True)
                        stopped.set()
                        cancel(device)

                    @callback_type
                    def receive(data, size, _):
                        if stopped.is_set():
                            cancel(device)
                            return
                        try:
                            blocks.put_nowait(c.string_at(data, size))
                            counters['received'] += size
                            counters['max_queue'] = max(counters['max_queue'], blocks.qsize())
                        except queue.Full:
                            # Never silently lose IQ: disconnect a stalled client.
                            stop('IQ queue full')

                    def capture():
                        result = read(device, receive, None, 8, args.block)
                        print(f'Capture ended: {result}', flush=True)
                        stopped.set()

                    def send():
                        try:
                            while not stopped.is_set():
                                try:
                                    block = blocks.get(timeout=0.1)
                                except queue.Empty:
                                    continue
                                began = time.monotonic()
                                client.sendall(block)
                                counters['max_send_ms'] = max(counters['max_send_ms'], round((time.monotonic() - began) * 1000))
                                counters['sent'] += len(block)
                        except OSError as error:
                            stop(f'send: {error}')

                    reset(device)
                    capture_thread = threading.Thread(target=capture)
                    send_thread = threading.Thread(target=send)
                    capture_thread.start()
                    send_thread.start()
                    pending = bytearray()
                    try:
                        while not stopped.is_set():
                            try:
                                data = client.recv(1024)
                            except socket.timeout:
                                continue
                            if not data:
                                print('Client closed socket', flush=True)
                                break
                            pending.extend(data)
                            while len(pending) >= 5:
                                command, value = struct.unpack('>BI', pending[:5])
                                del pending[:5]
                                if command in commands:
                                    began = time.monotonic()
                                    result = commands[command](device, value)
                                    counters['commands'] += 1
                                    elapsed = time.monotonic() - began
                                    if command == 1:
                                        counters['tunes'] += 1
                                        counters['max_tune_ms'] = max(counters['max_tune_ms'], round(elapsed * 1000))
                                        if counters['tunes'] % 25 == 0:
                                            print(f'Tuning: {counters}', flush=True)
                                    if elapsed > .1:
                                        print(f'Command {command} value={value} took {elapsed:.3f}s', flush=True)
                                    if result < 0:
                                        print(f'Command {command}: {result}', flush=True)
                    except OSError as error:
                        print(f'Command socket: {error}', flush=True)
                    finally:
                        stop('client disconnected')
                        capture_thread.join()
                        send_thread.join()
                        commands[14](device, 0)
                        print('Disconnected', flush=True)
    finally:
        close_device(device)
        dll_dir.close()


if __name__ == '__main__':
    main()
