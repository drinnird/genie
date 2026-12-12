"""Synthetic clinical fixtures for routing and SQL regression, not clinical data."""
import pathlib, sqlite3, sys
from contextlib import closing
root=pathlib.Path(sys.argv[1])/'medical_library_v1';root.mkdir(parents=True,exist_ok=True)
with closing(sqlite3.connect(root/'medical-monographs.db')) as d:
    d.executescript('''CREATE TABLE library_document(id INTEGER PRIMARY KEY, source_key TEXT, dataset TEXT, dataset_title TEXT, title TEXT, global_id TEXT, modified TEXT); CREATE TABLE library_section(id INTEGER PRIMARY KEY, doc_id INTEGER, label TEXT, tag TEXT, body TEXT, raw_html TEXT); CREATE TABLE library_term(doc_id INTEGER, kind TEXT, term TEXT); CREATE TABLE library_meta(key TEXT,value TEXT);''')
    def doc(i,title,ds='patch_f',key=None):d.execute('INSERT INTO library_document VALUES(?,?,?,?,?,?,?)',(i,key or f'demo:{i}',ds,'Synthetic reference',title,str(i),'2026-01-01'))
    def sec(i,di,label,body,html=''):d.execute('INSERT INTO library_section VALUES(?,?,?,?,?,?)',(i,di,label,'',body,html))
    doc(1,'Metoprolol');sec(1,1,'Name','Metoprolol');sec(2,1,'Pharmacology / Mechanism of Action','Synthetic mechanism description for testing retrieval only.');sec(3,1,'Monitoring Parameters','Synthetic monitoring description for testing followup retrieval only.')
    doc(2,'Acetaminophen');sec(4,2,'Dosages / Dosing: Adult','Synthetic routine dosing content must not appear for toxicology.');sec(5,2,'Adverse Reactions / Toxicology','Toxicology\nAcetaminophen','<a href="demo:3">Acetaminophen</a>');doc(3,'Synthetic toxicology document','demo_tox');sec(6,3,'Toxicology','Synthetic substantive toxicology information to exercise exact local reference resolution. Not clinical guidance.')
    doc(4,'Heart failure in adults','disandproc');sec(7,4,'Name','Heart failure in adults');sec(8,4,'The Basics','Synthetic heart failure overview. This substantive section is relevant to the medical topic.');sec(9,4,'Consumer Information Use and Disclaimer','Synthetic disclaimer not a substantive answer.')
    doc(5,'Acute liver failure in adults','disandproc');doc(6,'Open heart surgery','disandproc');doc(7,'Heart failure in children','disandproc');doc(8,'Unlinked Test Drug');sec(10,8,'Toxicology','Toxicology\nUnlinked Test Drug','<a href="https://example.invalid/never-fetch">Unlinked Test Drug</a>')
    d.commit()
with closing(sqlite3.connect(root/'trissels-iv-plain.db')) as d:
    cols='document_id method compat_type drug_1_document_id drug_2_document_id drug_1_name drug_2_name drug_1_conc drug_2_conc drug_1_units drug_2_units drug_1_vehicle drug_2_vehicle drug_1_manu drug_2_manu soln_document_id soln_name soln_conc soln_units soln_manu'.split()
    d.execute('CREATE TABLE compatibility('+','.join(c+' TEXT' for c in cols)+')');d.execute('CREATE TABLE field(id INTEGER,document_id TEXT,fieldtype_id TEXT,content TEXT)')
    for id,code,conc,author,physical,chemical in [('6286821','C','20','Berti','Physically compatible.','Chemically stable.'),('7346233','I','40','Ross','No visible particles. Instrumental analysis found excessive subvisible particles; physically incompatible.','Not assessed in this study.')]:
        r=dict(document_id=id,method='Ysite',compat_type=code,drug_1_document_id='1',drug_2_document_id='2',drug_1_name='Cefepime hydrochloride',drug_2_name='Vancomycin hydrochloride',drug_1_conc=conc,drug_2_conc='5',drug_1_units='mg/mL',drug_2_units='mg/mL',drug_1_vehicle='NS',drug_2_vehicle='NS',drug_1_manu='Demo',drug_2_manu='Demo')
        d.execute('INSERT INTO compatibility VALUES('+','.join('?' for c in cols)+')',[r.get(c) for c in cols]);d.executemany('INSERT INTO field VALUES(?,?,?,?)',[(int(id)*10+j,id,str(ft),body) for j,(ft,body) in enumerate([(94,author+' et al. Synthetic citation.'),(2536,physical),(2537,chemical),(84,'Synthetic method description')])])
    d.commit()
with closing(sqlite3.connect(root/'calc-plain.db')) as d:
    d.executescript("CREATE TABLE document(id INTEGER,title TEXT,chapter_id INTEGER); CREATE TABLE field(id INTEGER,document_id INTEGER,fieldtype_id INTEGER,content TEXT); INSERT INTO document VALUES(1,'Creatinine Clearance by Cockcroft-Gault',11763); INSERT INTO field VALUES(1,1,2462,'Synthetic equation reference only');");d.commit()
# Add index fixture from local synthetic content.
import importlib.util
spec=importlib.util.spec_from_file_location('knowledge',pathlib.Path(__file__).resolve().parents[2]/'tools'/'build_knowledge_index.py');knowledge=importlib.util.module_from_spec(spec);spec.loader.exec_module(knowledge)
knowledge.build(root/'medical-monographs.db',root/'medical-knowledge.db',False)
