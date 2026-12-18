"""Start the three simultaneous simulator stations for LoraAndroidTest."""
import sys

sys.path.insert(0, sys.argv[1])
from simulator import PROFILES, Server
from test_simulator import signal

# Each open variant occupies the same frequency as its encrypted counterpart.
modes = ("LoRa", "MeshCore RAW", "Meshtastic open") if "--open" in sys.argv else ("LoRa scan", "MeshCore", "Meshtastic")
with Server(("127.0.0.1", int(sys.argv[2]))) as server:
    server.config = dict(noise=-42, stations=[signal(m, hz=PROFILES[m][0]) for m in modes])
    server.serve_forever()
