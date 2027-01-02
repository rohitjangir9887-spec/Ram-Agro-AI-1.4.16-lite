import re,zipfile,io,collections,hashlib,math,sys
from pathlib import Path
# Run manually only with an already downloaded, verified GeoNames source snapshot.
# No build-time or runtime network access.
import argparse
parser=argparse.ArgumentParser()
parser.add_argument('source_dir',type=Path,help="Directory containing the exact documented India ZIP and admin code files")
parser.add_argument('--repo',type=Path,default=Path(__file__).resolve().parents[2])
args=parser.parse_args()
repo=args.repo
folder=args.source_dir
expected={
    'IN.zip': '74bf36aec6c5cf276c650da72da46f907cb154edd33ba9071df1df3e3a11ebf3',
    'admin1CodesASCII.txt': 'f8f097f17c62ce2d751a235be3cae5ca5d099c5794d8eab3afb0385f08f05813',
    'admin2Codes.txt': '79f79725f030700ef3ddf47c0599a1106811963807be58e7f9404815d67d12c0',
}
for name,digest in expected.items():
    if hashlib.sha256((folder/name).read_bytes()).hexdigest()!=digest:
        raise SystemExit(f'{name}: different source snapshot; review provenance and update expected digest first.')

target=repo/'farmtools/src/main/java/com/ramagro/ai/data/seed'
base=(target/'FarmPublicTownData.kt').read_text()
old=[]
# Exact legacy prefix, preserving old rows, lookup IDs, names, coordinates and index.
for block in re.findall(r'"""(.*?)"""',base,re.S):
    for l in block.splitlines():
        if not l.strip():continue
        f=l.split('\t')
        assert len(f)==10 and f[0].isdigit(),l[:120]
        old.append(f)
assert len(old)==6486 and len({f[0] for f in old})==6486
assert hashlib.sha256('\n'.join(r[0] for r in old).encode()).hexdigest()=='a9cdff3fe21e93ffb5e391dc68376d55c5daba1ffa93eba65d23e235fa4875df'
oldids={x[0] for x in old}
states={}
districts={}
for x in old:
    states.setdefault(x[5],collections.Counter())[x[6]]+=1
    districts.setdefault((x[5],x[3]),collections.Counter())[x[4]]+=1
def label(m,k,default):
    return m[k].most_common(1)[0][0] if k in m else default
s1={x.split('\t')[0]:x.split('\t')[2] for x in (folder/'admin1CodesASCII.txt').read_text().splitlines() if x.startswith('IN.')}
s2={x.split('\t')[0]:x.split('\t')[2] for x in (folder/'admin2Codes.txt').read_text().splitlines() if x.startswith('IN.')}
def good(s):
    return bool(s.strip()) and len(s)<=200 and all(ord(c)>=32 and ord(c)!=127 and c not in '\r\n\t' for c in s) and '"""' not in s and '$' not in s
stats=collections.Counter(); rows=[]
z=zipfile.ZipFile(folder/'IN.zip')
assert z.testzip() is None
with io.TextIOWrapper(z.open('IN.txt'),encoding='utf-8') as f:
    for l in f:
        a=l.rstrip('\n').split('\t')
        if len(a)!=19 or a[6]!='P' or a[8]!='IN' or a[7] not in ('PPL','PPLC','PPLA','PPLA2','PPLA3','PPLA4','PPLA5') or a[0] in oldids:continue
        pop=int(a[14] or 0)
        hi=next((x for x in [a[1],*a[3].split(',')] if good(x) and re.fullmatch(r'[\u0900-\u097f .\-]+',x) and re.search('[\u0904-\u0939]',x)),None)
        if pop<=0 and not hi:continue
        state=s1.get('IN.'+a[10]);district=s2.get('IN.'+a[10]+'.'+a[11])
        if not state or not district or not a[2] or not a[0].isdigit():stats['missing admin or name']+=1;continue
        lat,lon=map(float,a[4:6])
        if not (math.isfinite(lat) and math.isfinite(lon) and -90<=lat<=90 and -180<=lon<=180):stats['invalid coords']+=1;continue
        record=[a[0],a[2],hi or a[2],district,label(districts,(state,district),district),state,label(states,state,state),f'{lat:.4f}',f'{lon:.4f}',str(pop)]
        if not all(good(i) for i in record):stats['bad field']+=1;continue
        rows.append(record)
        stats['knownpop' if pop else 'script-only']+=1
# Stable supplemental order independent of the old town list. Unknown population remains 0, never treated as a known zero.
rows.sort(key=lambda f:(f[5].casefold(),f[1].casefold(),int(f[0])))
assert len(rows)==916 and len({r[0] for r in rows})==len(rows) and not set(r[0] for r in rows)&oldids
print('stats',stats,'supplement',len(rows),'total',len(rows)+len(old),'states',len({r[5] for r in old+rows}))
for suffix,part in zip(['A','B'],[rows[:len(rows)//2],rows[len(rows)//2:]]):
    lines=['\t'.join(f) for f in part]
    blocks=[]; block=[]; size=0
    for line in lines:
        # 24 KB UTF-8 blocks safely within JVM modified UTF-8 limits and small Kotlin sources.
        b=len(line.encode('utf-8'))+1
        if size+b>24_000:
            blocks.append('\n'.join(block)); block=[];size=0
        block.append(line);size+=b
    if block:blocks.append('\n'.join(block))
    out='''package com.ramagro.ai.data.seed

/** GeoNames India country dump, CC BY 4.0. Supplemental public settlement records only.
 * Do not reorder the original 6,486 records; see docs/farm-tools/public-data.md. */
internal object FarmSupplementalTownData'''+suffix+''' {
    val blocks = arrayOf(
'''+',\n'.join('        """'+x+'"""' for x in blocks)+'''
    )
}
'''
    path=target/('FarmSupplementalTownData'+suffix+'.kt')
    path.write_text(out)
    print(path.name,len(out.encode()),'rows',len(part))
