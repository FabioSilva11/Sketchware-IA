"""Generate a tiny, standalone GLB 2.0 with visible geometry for reproducible tests."""
import json
import struct
import sys
from pathlib import Path
positions = [-.5,0.,-.5, .5,0.,-.5, .5,0.,.5, -.5,0.,.5, 0.,1.25,0.]
indices = [0,1,4,1,2,4,2,3,4,3,0,4,0,3,2,2,1,0]
data = struct.pack("<15f18H", *positions, *indices)
gltf = {"asset":{"version":"2.0"},"buffers":[{"byteLength":len(data)}],
        "bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":60,"target":34962},
                       {"buffer":0,"byteOffset":60,"byteLength":36,"target":34963}],
        "accessors":[{"bufferView":0,"componentType":5126,"count":5,"type":"VEC3","min":[-.5,0,-.5],"max":[.5,1.25,.5]},
                     {"bufferView":1,"componentType":5123,"count":18,"type":"SCALAR"}],
        "materials":[{"doubleSided":True,"pbrMetallicRoughness":{"baseColorFactor":[.05,.78,.19,1],
                        "metallicFactor":0,"roughnessFactor":.85}}],
        "meshes":[{"primitives":[{"attributes":{"POSITION":0},"indices":1,"material":0}]}],
        "nodes":[{"name":"Pyramid","mesh":0}],"scenes":[{"nodes":[0]}],"scene":0}
source = json.dumps(gltf, separators=(",",":")).encode()
source += b" " * (-len(source) % 4)
Path(sys.argv[1]).write_bytes(struct.pack("<III", 0x46546c67, 2, 28 + len(source) + len(data))
    + struct.pack("<II", len(source), 0x4e4f534a) + source
    + struct.pack("<II",len(data),0x004e4942) + data)
