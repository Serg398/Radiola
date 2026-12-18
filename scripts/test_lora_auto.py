"""Run with the simulator Python: test_lora_auto.py ../RadiolaSimulator /tmp/lora_test"""
import subprocess
import sys
import tempfile
from pathlib import Path

import numpy as np

sys.path.insert(0, sys.argv[1])
from make_mesh import vector
from packets import chirps, RATE

rng = np.random.default_rng(42)
with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp) / "scan.iq"
    expected = []
    with path.open("wb") as out:
        for sf in range(7, 13):
            for shift in range(4):
                bw = 500000 >> shift
                sync = (0x12, 0x34, 0x2b, 0xa7, 0x0f, 0xf0)[(sf + shift) % 6]
                cr = 1 + (sf + shift) % 4
                data = bytes([sf, shift, cr, sync])
                v = vector(data, sf, bw, cr, 8, sync)
                x = chirps(v)
                # Different burst alignment, modest oscillator error and noise.
                x *= np.exp(2j * np.pi * 137 / RATE * np.arange(len(x)))
                y = np.pad(x, (rng.integers(0, 23000), 400)).view(np.float32)
                y *= 34
                y += rng.standard_normal(len(y), dtype=np.float32) * 2 + 128
                y.astype(np.uint8).tofile(out)
                expected.append(f"{sf} {bw} {sync} {cr} {data.hex()}")
    def check(sf=0, bw=0, sync=-1):
        args = [sys.argv[2], str(sf), str(bw), str(sync), str(path)]
        actual = subprocess.check_output(args, text=True).splitlines()
        matches = [line for line in expected if all(
            f == auto or f == int(v) for f, auto, v in zip((sf, bw, sync), (0, 0, -1), line.split()))]
        assert actual == matches, (sf, bw, sync, set(matches)-set(actual), set(actual)-set(matches))
        print(sf, bw, sync, len(actual), "OK")
    check()
    check(sf=9)
    check(bw=125000)
    check(sync=0x34)
    check(12, 62500)
    check(7, 125000, 0x34)  # Mismatched sync word.
    expected.clear()
    with path.open("wb") as out:
        for sync in (0, 0xff):
            data = b"edge"
            v = vector(data, 7, 125000, 1, 8, sync)
            (chirps(v).view(np.float32) * 40 + 128).astype(np.uint8).tofile(out)
            expected.append(f"7 125000 {sync} 1 {data.hex()}")
        # Finish the trailing integrate-and-dump window after the RF burst.
        out.write(bytes([128]) * 512)
    check()
    check(sync=0xff)
    expected.clear()
    rng.integers(112, 144, RATE, dtype=np.uint8).tofile(path)
    check()

    # An out-of-channel carrier must not prevent AUTO from finding the preamble.
    from packets import MESH
    v = MESH["LoRa"]
    rng = np.random.default_rng(173)
    burst = chirps(v)
    signal = np.concatenate([np.pad(burst, (rng.integers(30000, 70000), 5000)) for _ in range(12)])
    noise = rng.standard_normal(2 * len(signal), dtype=np.float32).view(np.complex64)
    expected = [f"{v['sf']} {v['bw']} {v['sync']} {v['cr']} {v['payload']}"] * 12
    for hz, amplitude in [(0, 0), (350000, 24), (350000, 48), (-350000, 48)]:
        tone = amplitude * np.exp(2j * np.pi * hz * (np.arange(len(signal)) / RATE))
        iq = (24 * signal + tone + 2 * noise).astype(np.complex64)
        (128 + iq.view(np.float32)).astype(np.uint8).tofile(path)
        print("carrier", hz, amplitude)
        check()
        check(v["sf"], v["bw"], v["sync"])
