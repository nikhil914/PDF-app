import sys,struct,collections,re
d=open(sys.argv[1],"rb").read(); e="<" if d[:4] in(b"\xd4\xc3\xb2\xa1",b"\x4d\x3c\xb2\xa1") else ">"
o=24; c=collections.Counter()
while o+16<=len(d):
    n=struct.unpack(e+"I",d[o+8:o+12])[0]; p=d[o+16:o+16+n]; o+=16+n
    for m in re.finditer(rb"(?:[\x01-\x3f][A-Za-z0-9_-]+){2,}\x00\x00[\x01\x1c\x41]\x00\x01",p):
        q=m[0][:-5]; r=[]
        while q and q[0]<len(q): r.append(q[1:q[0]+1].decode(errors="replace")); q=q[q[0]+1:]
        c["dns "+".".join(r)]+=1
    if len(p)>60 and b"\x16\x03\x01" in p[:90]:
        for m in re.findall(rb"\x00([\x04-\x60])((?:[a-z0-9-]+\.)+[a-z]{2,})",p): c["tls "+m[1].decode()]+=1
print(len(d),"bytes"); [print(v,k) for k,v in c.most_common()]
