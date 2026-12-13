#!/usr/bin/env python3
"""GGUF tensor inventory for mixed-quantization planning (batch 6 prep).

Pure-stdlib GGUF header parser: lists every tensor with its ggml type,
dimensions and byte size, grouped by type. This is the inventory step a
future per-tensor requantization tool needs (which tensors dominate size,
which are already quantized, which are sensitive F32/F16 norms/embeddings).

Usage: python3 scripts/gguf_inventory.py <model.gguf> [--json]

No model is modified. Requantization itself (dequantize -> requantize per
tensor with block formats) is deliberately NOT implemented here: it needs
the gguf-py writer path and a device RTF/quality comparison protocol first.
"""
import json
import struct
import sys
from collections import defaultdict

GGUF_MAGIC = 0x46554747  # "GGUF"
GGML_TYPE_NAMES = {
    0: "F32", 1: "F16", 2: "Q4_0", 3: "Q4_1", 6: "Q5_0", 7: "Q5_1",
    8: "Q8_0", 9: "Q8_1", 10: "Q2_K", 11: "Q3_K", 12: "Q4_K", 13: "Q5_K",
    14: "Q6_K", 15: "Q8_K", 16: "IQ2_XXS", 17: "IQ2_XS", 18: "IQ3_XXS",
    19: "IQ1_S", 20: "IQ4_NL", 21: "IQ3_S", 22: "IQ2_S", 23: "IQ4_XS",
    24: "I8", 25: "I16", 26: "I32", 27: "I64", 28: "F64", 29: "IQ1_M",
    30: "BF16",
}
# bytes per block and elements per block for common types (ggml plateaus)
BLOCK_INFO = {
    # type: (block_bytes, block_elems)
    0: (4, 1), 1: (2, 1), 30: (2, 1),
    2: (18, 32), 3: (20, 32), 6: (22, 32), 7: (24, 32), 8: (34, 32),
    12: (144, 256), 13: (176, 256), 14: (210, 256), 15: (292, 256),
}


class Reader:
    def __init__(self, data: bytes):
        self.data = data
        self.pos = 0

    def take(self, n):
        chunk = self.data[self.pos:self.pos + n]
        if len(chunk) < n:
            raise ValueError("truncated GGUF")
        self.pos += n
        return chunk

    def u(self, fmt):
        size = struct.calcsize(fmt)
        return struct.unpack(fmt, self.take(size))[0]

    def string(self):
        n = self.u("<Q")
        return self.take(n).decode("utf-8", "replace")


def skip_value(r: Reader, vtype: int):
    # GGUF metadata value types: 0=u8 1=i8 2=u16 3=i16 4=u32 5=i32 6=f32
    # 7=bool 8=string 9=array 10=u64 11=i64 12=f64
    sizes = {0: 1, 1: 1, 2: 2, 3: 2, 4: 4, 5: 4, 6: 4, 7: 1, 10: 8, 11: 8, 12: 8}
    if vtype in sizes:
        r.take(sizes[vtype])
    elif vtype == 8:  # string
        r.string()
    elif vtype == 9:  # array
        etype = r.u("<I")
        n = r.u("<Q")
        if etype == 8:
            for _ in range(n):
                r.string()
        else:
            r.take(sizes[etype] * n)
    else:
        raise ValueError(f"unknown GGUF value type {vtype}")


def parse_inventory(data: bytes) -> list[dict]:
    r = Reader(data)
    magic = r.u("<I")
    if magic != GGUF_MAGIC:
        raise ValueError(f"bad magic {magic:#x} (not a GGUF file)")
    version = r.u("<I")
    if version < 2:
        raise ValueError(f"unsupported GGUF version {version}")
    tensor_count = r.u("<Q")
    kv_count = r.u("<Q")
    for _ in range(kv_count):
        r.string()          # key
        vtype = r.u("<I")   # value type
        skip_value(r, vtype)
    tensors = []
    for _ in range(tensor_count):
        name = r.string()
        ndims = r.u("<I")
        dims = [r.u("<Q") for _ in range(ndims)]
        ttype = r.u("<I")
        offset = r.u("<Q")
        nelems = 1
        for d in dims:
            nelems *= d
        info = BLOCK_INFO.get(ttype)
        if info:
            bbytes, belems = info
            nbytes = (nelems // belems) * bbytes if belems else 0
        else:
            nbytes = -1  # unknown block layout: report raw element count only
        tensors.append({
            "name": name,
            "type": GGML_TYPE_NAMES.get(ttype, f"TYPE_{ttype}"),
            "type_id": ttype,
            "dims": dims,
            "elements": nelems,
            "bytes": nbytes,
            "offset": offset,
        })
    return tensors


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    with open(argv[1], "rb") as f:
        data = f.read()
    tensors = parse_inventory(data)
    if "--json" in argv:
        print(json.dumps(tensors, ensure_ascii=False, indent=1))
        return 0
    by_type = defaultdict(lambda: [0, 0, 0])
    for t in tensors:
        agg = by_type[t["type"]]
        agg[0] += 1
        agg[1] += t["elements"]
        agg[2] += max(t["bytes"], 0)
    total_bytes = sum(max(t["bytes"], 0) for t in tensors)
    print(f"tensors={len(tensors)} known_bytes={total_bytes} ({total_bytes / 1e6:.1f} MB)")
    for tname in sorted(by_type, key=lambda k: -by_type[k][2]):
        count, elems, nbytes = by_type[tname]
        print(f"  {tname:8s} tensors={count:5d} elements={elems:>13,} bytes={nbytes:>13,}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
