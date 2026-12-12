#!/usr/bin/env python3
"""Build a local discovery index from an authorized prepared monograph DB. Never modifies input."""
import argparse, base64, json, pathlib, re, sqlite3, tempfile, os
from contextlib import closing
from html.parser import HTMLParser

class Links(HTMLParser):
    def __init__(self): super().__init__(convert_charrefs=True); self.keys=[]
    def handle_starttag(self, tag, attrs):
        if tag=='a': self.keys.extend(v.lstrip('#') for k,v in attrs if k=='href' and v)

def norm(s): return ' '.join(re.findall(r'[^\W_]+',s.lower(),re.UNICODE))
def substantive(label):
    n=norm(label); leaf=norm(label.split('/')[-1]);return not (leaf in {'name','pronunciation','index terms','images','references','brand names us','brand names canada'} or 'references' in n or 'disclaimer' in n or 'pricing' in n)

def build(src,output,semantic=True):
    src=pathlib.Path(src).resolve();output=pathlib.Path(output).resolve()
    if src==output or output.exists(): raise ValueError('Output must be a new file')
    output.parent.mkdir(parents=True,exist_ok=True)
    fd,path=tempfile.mkstemp(dir=output.parent,prefix='knowledge-',suffix='.db');os.close(fd)
    tmp=pathlib.Path(path)
    try:
        with closing(sqlite3.connect(src.as_uri()+'?mode=ro',uri=True)) as a, closing(sqlite3.connect(tmp)) as b:
            b.executescript('''CREATE TABLE knowledge_meta(key TEXT PRIMARY KEY,value TEXT NOT NULL);
            CREATE TABLE knowledge_doc(source_key TEXT PRIMARY KEY,title TEXT NOT NULL,dataset TEXT NOT NULL,global_id TEXT,modified TEXT);
            CREATE INDEX kd_title ON knowledge_doc(title COLLATE NOCASE);
            CREATE INDEX kd_global ON knowledge_doc(global_id);
            CREATE TABLE knowledge_edge(source_key TEXT,target_key TEXT,kind TEXT,section_id INTEGER,PRIMARY KEY(source_key,target_key,kind,section_id));
            CREATE INDEX ke_source ON knowledge_edge(source_key);
            CREATE VIRTUAL TABLE knowledge_fts USING fts4(source_key,title,label,body,section_id,tokenize=unicode61,notindexed=source_key,notindexed=section_id);
            CREATE TABLE knowledge_vector(source_key TEXT PRIMARY KEY,vector TEXT NOT NULL);
            CREATE TABLE knowledge_term(term TEXT PRIMARY KEY,vector TEXT NOT NULL);''')
            docs=list(a.execute("SELECT id,source_key,title,dataset,global_id,modified FROM library_document WHERE dataset!='preglac_f' ORDER BY id"));keys={r[1] for r in docs}
            b.executemany('INSERT INTO knowledge_doc VALUES(?,?,?,?,?)',[r[1:] for r in docs]); corpus=[]
            for i,(did,key,title,dataset,gid,modified) in enumerate(docs):
                parts=[title+' '+title+' '+title]; batch=[];edges=[]
                for sid,label,body,raw in a.execute('SELECT id,label,body,raw_html FROM library_section WHERE doc_id=? ORDER BY id',(did,)):
                    parser=Links();parser.feed(raw or '');parser.close()
                    edges.extend((key,target,'exact_local_href',sid) for target in set(parser.keys)&keys if target!=key)
                    if substantive(label) and len(body.strip())>=40:
                        # Index bounded source excerpts; no source text is served from this sidecar.
                        batch.append((key,title,label," ".join(dict.fromkeys(norm(body[:12000]).split())),sid));parts.append(label+' '+body[:1600])
                b.executemany('INSERT INTO knowledge_fts VALUES(?,?,?,?,?)',batch)
                b.executemany('INSERT OR IGNORE INTO knowledge_edge VALUES(?,?,?,?)',edges)
                if semantic: corpus.append(' '.join(parts)[:24000])
                if (i+1)%2000==0: print('Indexed',i+1,'/',len(docs),flush=True)
            # Shared global identifiers are only candidate relationships, not equivalence.
            b.execute("INSERT OR IGNORE INTO knowledge_edge SELECT a.source_key,b.source_key,'shared_global_candidate',0 FROM knowledge_doc a JOIN knowledge_doc b ON a.global_id=b.global_id AND a.source_key!=b.source_key WHERE a.global_id NOT IN ('','0') AND a.global_id IS NOT NULL AND a.title=b.title COLLATE NOCASE")
            dims=0
            if semantic and len(corpus)>=3:
                import numpy as np
                from sklearn.feature_extraction.text import TfidfVectorizer
                from sklearn.decomposition import TruncatedSVD
                from sklearn.preprocessing import normalize
                v=TfidfVectorizer(token_pattern=r'(?u)\b[^\W_]{2,}\b',max_features=24000,min_df=1 if len(corpus)<20 else 2,sublinear_tf=True)
                x=v.fit_transform(corpus);dims=min(48,x.shape[0]-1,x.shape[1]-1)
                if dims>=2:
                    svd=TruncatedSVD(n_components=dims,random_state=42,n_iter=5)
                    vectors=normalize(svd.fit_transform(x)); terms=svd.components_.T*v.idf_[:,None]
                    def enc(row):return base64.b64encode(np.rint(np.clip(row,-1,1)*127).astype('int8').tobytes()).decode('ascii')
                    # Preserve relative term weights using a single global scale.
                    scale=max(float(np.abs(terms).max()),1e-9)
                    b.executemany('INSERT INTO knowledge_vector VALUES(?,?)',((r[1],enc(vec)) for r,vec in zip(docs,vectors)))
                    b.executemany('INSERT INTO knowledge_term VALUES(?,?)',((term,enc(vec/scale)) for term,vec in zip(v.get_feature_names_out(),terms)))
                else: dims=0
            b.executemany('INSERT INTO knowledge_meta VALUES(?,?)',[('format','geniex-knowledge-v1'),('semantic_dimensions',str(dims)),('document_count',str(len(docs))),('source_size',str(src.stat().st_size))]);b.commit()
            if b.execute('PRAGMA quick_check').fetchone()[0]!='ok':raise RuntimeError('Index integrity check failed')
        os.replace(tmp,output);print('Created',output,'documents',len(docs),'latent dimensions',dims)
    finally: tmp.unlink(missing_ok=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('monographs',type=pathlib.Path);p.add_argument('--output',type=pathlib.Path,default=pathlib.Path('medical-knowledge.db'));p.add_argument('--lexical-only',action='store_true');a=p.parse_args();build(a.monographs,a.output,not a.lexical_only)
