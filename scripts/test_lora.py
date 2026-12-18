"""Run with the simulator's Python environment. Pass simulator root and compiled lora_test."""
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, sys.argv[1])
import numpy as np
from packets import MESH, chirps
from signals import Mixer
from test_simulator import signal

with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp) / "burst.iq"
    for mode, profile in MESH.items():
        center = 868100000
        args = [sys.argv[2], *[str(profile[k]) for k in ("sf", "bw", "sync")], str(path)]
        for offset in (0, 137, -340):
            mixer = Mixer(dict(stations=[signal(mode, hz=center+offset, db=-18)], noise=-40), seed=42)
            iq = b"".join(mixer.render(center) for _ in range(10))
            for skip in (0, 113, 2529, 7851):
                path.write_bytes(iq[2*skip:])
                output = subprocess.check_output(args, text=True).strip()
                assert output == f"{profile['sf']} {profile['bw']} {profile['sync']} {profile['cr']} {profile['payload']}", (mode, offset, skip, output)
        path.write_bytes(iq[-120000:] * 5)
        assert not subprocess.check_output(args)
        # Destroy a full payload block, then verify that the receiver reacquires.
        damaged = dict(profile, symbols=profile["symbols"].copy())
        damaged["symbols"][8:12 + profile["cr"]] = [0] * (4 + profile["cr"])
        samples = chirps(damaged).view(np.float32)
        bad = (128 + 40 * samples).astype(np.uint8).tobytes()
        path.write_bytes(bad)
        assert not subprocess.check_output(args)
        path.write_bytes(bad + iq)
        assert subprocess.check_output(args, text=True).strip() == f"{profile['sf']} {profile['bw']} {profile['sync']} {profile['cr']} {profile['payload']}"
        print(mode, "OK")
