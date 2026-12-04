import struct, sys

class Dex:
    def __init__(self, path):
        self.d = open(path, 'rb').read()
        d = self.d
        assert d[:4] == b'dex\n', 'not a dex'
        h = struct.unpack_from('<' + 'I' * 22, d, 0x20)
        (self.string_ids_size, self.string_ids_off,
         self.type_ids_size, self.type_ids_off,
         self.proto_ids_size, self.proto_ids_off,
         self.field_ids_size, self.field_ids_off,
         self.method_ids_size, self.method_ids_off,
         self.class_defs_size, self.class_defs_off) = h[6:18]
        self.strings = [self._string(struct.unpack_from('<I', d, self.string_ids_off + 4 * i)[0])
                        for i in range(self.string_ids_size)]
        self.types = [self.strings[struct.unpack_from('<I', d, self.type_ids_off + 4 * i)[0]]
                      for i in range(self.type_ids_size)]
        self.protos = []
        for i in range(self.proto_ids_size):
            _, ret, params = struct.unpack_from('<III', d, self.proto_ids_off + 12 * i)
            plist = self._type_list(params)
            self.protos.append((self.types[ret], [self.types[t] for t in plist]))
        self.fields = []
        for i in range(self.field_ids_size):
            cls, typ, name = struct.unpack_from('<HHI', d, self.field_ids_off + 8 * i)
            self.fields.append((self.types[cls], self.types[typ], self.strings[name]))
        self.methods = []
        for i in range(self.method_ids_size):
            cls, proto, name = struct.unpack_from('<HHI', d, self.method_ids_off + 8 * i)
            self.methods.append((self.types[cls], self.protos[proto], self.strings[name]))

    def _uleb(self, p):
        r = s = 0
        while True:
            b = self.d[p]; p += 1
            r |= (b & 0x7f) << s
            if not b & 0x80: return r, p
            s += 7

    def _string(self, off):
        _, p = self._uleb(off)
        end = self.d.index(b'\x00', p)
        return self.d[p:end].decode('utf-8', 'replace')

    def _type_list(self, off):
        if off == 0: return []
        n = struct.unpack_from('<I', self.d, off)[0]
        return list(struct.unpack_from('<%dH' % n, self.d, off + 4))

    ACC = [(0x1,'public'),(0x2,'private'),(0x4,'protected'),(0x8,'static'),(0x10,'final'),
           (0x400,'abstract'),(0x100,'native'),(0x200,'interface'),(0x20,'synchronized')]

    def flags(self, f):
        return ' '.join(n for b, n in self.ACC if f & b)

    def classes(self):
        d = self.d
        for i in range(self.class_defs_size):
            (cls_idx, acc, super_idx, ifaces_off, src, ann, data_off, sv) = struct.unpack_from('<8I', d, self.class_defs_off + 32 * i)
            name = self.types[cls_idx]
            sup = self.types[super_idx] if super_idx != 0xffffffff else '-'
            yield name, sup, acc, data_off

    def class_members(self, data_off):
        if data_off == 0: return [], []
        p = data_off
        sf, p = self._uleb(p); inf, p = self._uleb(p); dm, p = self._uleb(p); vm, p = self._uleb(p)
        def read_fields(n, p):
            out = []; idx = 0
            for _ in range(n):
                diff, p = self._uleb(p); acc, p = self._uleb(p)
                idx += diff
                out.append((self.fields[idx], acc))
            return out, p
        def read_methods(n, p):
            out = []; idx = 0
            for _ in range(n):
                diff, p = self._uleb(p); acc, p = self._uleb(p); code, p = self._uleb(p)
                idx += diff
                out.append((self.methods[idx], acc))
            return out, p
        sfields, p = read_fields(sf, p)
        ifields, p = read_fields(inf, p)
        dmeths, p = read_methods(dm, p)
        vmeths, p = read_methods(vm, p)
        return sfields + ifields, dmeths + vmeths

def short(t):
    m = {'V':'void','Z':'boolean','B':'byte','S':'short','C':'char','I':'int','J':'long','F':'float','D':'double'}
    arr = 0
    while t.startswith('['):
        arr += 1; t = t[1:]
    base = m.get(t, t[1:-1].replace('/', '.') if t.startswith('L') else t)
    return base + '[]' * arr

if __name__ == '__main__':
    dx = Dex(sys.argv[1])
    prefix = sys.argv[2] if len(sys.argv) > 2 else ''
    for name, sup, acc, data_off in dx.classes():
        if not name.startswith(prefix): continue
        fields, methods = dx.class_members(data_off)
        print(f"CLASS {name} extends {sup} [{dx.flags(acc)}]")
        for (c, t, n), fa in fields:
            print(f"  FIELD {dx.flags(fa)} {short(t)} {n}")
        for (c, (ret, params), n), ma in methods:
            print(f"  METHOD {dx.flags(ma)} {short(ret)} {n}({', '.join(short(p) for p in params)})")
