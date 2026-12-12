import sys, sqlite3, pathlib, base64
from contextlib import closing
def enc(v): return '-' if v is None else '+'+base64.b64encode(str(v).encode()).decode()
for line in sys.stdin:
    try:
        path,query,*args=[base64.b64decode(s[1:]).decode() for s in line.rstrip('\n').split('\t')]
        with closing(sqlite3.connect(pathlib.Path(path).absolute().as_uri()+'?mode=ro',uri=True)) as d:
            c=d.execute(query,args)
            print('\t'.join(enc(x[0]) for x in c.description))
            for r in c:print('\t'.join(enc(x) for x in r))
            print('END',flush=True)
    except Exception as e:print('ERROR '+str(e),flush=True)
