import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "scripts"))
FIXTURE = os.path.join(HERE, "fixtures", "mini.osm")
