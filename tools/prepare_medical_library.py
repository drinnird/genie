#!/usr/bin/env python3
"""Prepare standalone, offline Android medical SQLite files from authorized local copies.
No network, no clinical text in console. Stop all database writers before running.
"""
import argparse, json, pathlib, shutil, sqlite3, subprocess, tempfile, os
from html.parser import HTMLParser
from contextlib import closing

FILES = ('calc-plain.db','drugid-plain.db','interact-plain.db','trissels-iv-plain.db')
class Plain(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True); self.parts=[]; self.hidden=0
    def handle_starttag(self, tag, attrs):
        if tag in ('script','style'): self.hidden+=1
        if tag in ('p','div','br','li','tr','h1','h2','h3','h4','table'): self.parts.append('\n')
        if tag in ('td','th'): self.parts.append(' | ')
    def handle_endtag(self, tag):
        if tag in ('script','style'): self.hidden=max(0,self.hidden-1)
        if tag in ('p','div','li','tr','h1','h2','h3','h4','table'): self.parts.append('\n')
    def handle_data(self, data):
        if not self.hidden: self.parts.append(data)
def plain(s):
    p=Plain(); p.feed(s); p.close(); return '\n'.join(x.strip() for x in ''.join(p.parts).splitlines() if x.strip())
def scalar(v): return str(v) if isinstance(v,(str,int,float)) and not isinstance(v,bool) else ''
def fields(nodes, parent=''):
    if not isinstance(nodes,list): return
    for node in nodes:
        if not isinstance(node,dict): continue
        label=scalar(node.get('label')) or scalar(node.get('tag')) or 'Section'
        path=f'{parent} / {label}' if parent else label
        body=node.get('content')
        if isinstance(body,str) and body.strip(): yield path,scalar(node.get('tag')),body
        for child in ('children','nestedFields'): yield from fields(node.get(child),path)
def snapshot(src,dst):
    with tempfile.TemporaryDirectory(prefix='medsqlite_') as t:
        tmp=pathlib.Path(t)/src.name
        for suffix in ('','-wal'):
            p=pathlib.Path(str(src)+suffix)
            if p.is_file(): shutil.copy2(p,pathlib.Path(str(tmp)+suffix))
        # sqlite3.Connection.__exit__ commits/rolls back but does not close.
        # Close both handles before Windows removes the temporary directory.
        with closing(sqlite3.connect(tmp.as_uri()+'?mode=ro',uri=True)) as a, closing(sqlite3.connect(dst)) as b:
            a.backup(b); b.execute('PRAGMA journal_mode=DELETE'); b.commit()
            if b.execute('PRAGMA quick_check').fetchone()[0]!='ok': raise RuntimeError(f'Integrity check failed: {src.name}')
def convert(export,dst):
    counts={'seen':0,'included':0,'deleted':0,'inactive':0,'empty':0,'sections':0}
    with closing(sqlite3.connect(dst)) as db:
        db.executescript('''CREATE TABLE library_document(id INTEGER PRIMARY KEY, source_key TEXT NOT NULL UNIQUE, dataset TEXT NOT NULL, dataset_title TEXT, title TEXT NOT NULL, global_id TEXT, modified TEXT);
        CREATE TABLE library_section(id INTEGER PRIMARY KEY, doc_id INTEGER NOT NULL REFERENCES library_document(id), label TEXT NOT NULL, tag TEXT, body TEXT NOT NULL, raw_html TEXT NOT NULL);
        CREATE INDEX library_title ON library_document(title COLLATE NOCASE);
        CREATE INDEX library_sections ON library_section(doc_id);
        CREATE INDEX library_global ON library_document(global_id);
        CREATE TABLE library_term(doc_id INTEGER NOT NULL REFERENCES library_document(id), kind TEXT NOT NULL, term TEXT NOT NULL COLLATE NOCASE, PRIMARY KEY(doc_id,kind,term));
        CREATE INDEX library_term_lookup ON library_term(term COLLATE NOCASE);
        CREATE TABLE library_meta(key TEXT PRIMARY KEY,value TEXT NOT NULL);''')
        with export.open(encoding='utf-8-sig') as f:
            for lineno,line in enumerate(f,1):
                if not line.strip(): continue
                doc=json.loads(line); counts['seen']+=1
                if not isinstance(doc,dict): raise ValueError(f'Invalid document at line {lineno}')
                if not isinstance(doc.get('dMD'),dict) or doc['dMD'].get('dT')!='lexi-doc': continue
                if doc.get('deleted') is True: counts['deleted']+=1; continue
                c=doc.get('content')
                if not isinstance(c,dict): counts['empty']+=1; continue
                dataset=scalar(doc.get('datasetCode')) or scalar(c.get('datasetCode')) or 'unknown'; dt=scalar(c.get('datasetTitle'))
                if dataset=='preglac_f' or 'inactive' in dt.lower(): counts['inactive']+=1; continue
                title=scalar(c.get('title')).strip(); key=scalar(doc.get('_id')) or (dataset+':'+scalar(doc.get('id')))
                sections=[(label,tag,plain(raw),raw) for label,tag,raw in fields(c.get('fields'))]
                sections=[x for x in sections if x[2].strip()]
                if not title or not sections: counts['empty']+=1; continue
                cur=db.execute('INSERT INTO library_document(source_key,dataset,dataset_title,title,global_id,modified) VALUES(?,?,?,?,?,?)',(key,dataset,dt,title,scalar(c.get('globalId')),scalar(c.get('modified'))))
                db.executemany('INSERT INTO library_section(doc_id,label,tag,body,raw_html) VALUES(?,?,?,?,?)',[(cur.lastrowid,*x) for x in sections]); counts['included']+=1; counts['sections']+=len(sections)
                # Index terms are discovery hints, not validated synonyms (some are drug classes).
                terms=c.get('indexTerms')
                if isinstance(terms,dict):
                    db.executemany('INSERT OR IGNORE INTO library_term VALUES (?,?,?)',[(cur.lastrowid,str(kind),v.strip()) for kind,values in terms.items() if isinstance(values,list) for v in values if isinstance(v,str) and 2<=len(v.strip())<=255])
        if counts['included']==0: raise ValueError('No active medical documents decoded')
        db.execute('INSERT INTO library_meta VALUES (?,?)',('format','geniex-medical-v1')); db.execute('INSERT INTO library_meta VALUES (?,?)',('counts',json.dumps(counts))); db.commit()
        if db.execute('PRAGMA quick_check').fetchone()[0]!='ok': raise RuntimeError('Monograph integrity check failed')
    return counts

def main():
    p=argparse.ArgumentParser(description=__doc__); p.add_argument('root',type=pathlib.Path); p.add_argument('--cblite',type=pathlib.Path); p.add_argument('--output',type=pathlib.Path); p.add_argument('--ndjson',type=pathlib.Path,help='Use an existing authorized cblite NDJSON export instead'); p.add_argument('--sqlite-only',action='store_true'); a=p.parse_args(); root=a.root.resolve(); out=(a.output or root/'medical_import').resolve()
    if out.exists(): p.error('Output already exists; choose a new directory (never overwrites)')
    if not root.is_dir(): p.error('Root must be a directory')
    out.parent.mkdir(parents=True,exist_ok=True)
    stage=pathlib.Path(tempfile.mkdtemp(prefix='medical_prepare_',dir=out.parent))
    try:
        for name in FILES:
            src=root/name
            if not src.is_file(): print('Missing, skipped:',name); continue
            print('Preparing:',name,flush=True); snapshot(src,stage/name)
        if not a.sqlite_only:
            if a.ndjson: counts=convert(a.ndjson.resolve(),stage/'medical-monographs.db')
            else:
                bundles=[x for x in root.glob('*.cblite2') if (x/'db.sqlite3').is_file()]
                if len(bundles)!=1: raise ValueError('Expected exactly one .cblite2 directory; use --sqlite-only or --ndjson if needed')
                cli=a.cblite.resolve() if a.cblite else next((x.resolve() for x in (root/'cblite.exe',root/'cblite') if x.is_file()),None)
                if not cli or not cli.is_file(): raise ValueError('Provide --cblite path to the working executable')
                with tempfile.TemporaryDirectory(prefix='medcbl_') as t:
                    bundle=pathlib.Path(t)/'medical.cblite2'; bundle.mkdir(); export=pathlib.Path(t)/'export.json'
                    for suffix in ('','-wal'):
                        src=bundles[0]/('db.sqlite3'+suffix)
                        if src.is_file(): shutil.copy2(src,bundle/src.name)
                    print('Exporting Couchbase documents locally...',flush=True)
                    subprocess.run([str(cli),'cp','--careful',str(bundle),str(export)],check=True,stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,timeout=3600)
                    counts=convert(export,stage/'medical-monographs.db')
            print('Monographs:',json.dumps(counts),flush=True)
        if not list(stage.glob('*.db')): raise RuntimeError('No database prepared')
        stage.rename(out); print('Copy the .db files from',out,'to your phone. Keep them local.')
    finally:
        if stage.exists():
            try:
                shutil.rmtree(stage)
            except OSError as exc:
                print(f'Warning: temporary staging directory could not be removed: {stage} ({exc})', flush=True)
if __name__=='__main__': main()
