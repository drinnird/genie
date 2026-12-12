import importlib.util, pathlib, sqlite3, tempfile, hashlib, unittest, subprocess, sys
from contextlib import closing
ROOT=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('knowledge',ROOT/'tools'/'build_knowledge_index.py');k=importlib.util.module_from_spec(spec);spec.loader.exec_module(k)
class TestKnowledge(unittest.TestCase):
    def test_index_and_latent(self):
        with tempfile.TemporaryDirectory() as temp:
            subprocess.run([sys.executable,str(ROOT/'tests/medical/make_alpha2_fixture.py'),temp],check=True)
            src=pathlib.Path(temp)/'medical_library_v1'/'medical-monographs.db';before=hashlib.sha256(src.read_bytes()).digest();out=src.with_name('latent.db')
            k.build(src,out,True)
            self.assertEqual(before,hashlib.sha256(src.read_bytes()).digest())
            with closing(sqlite3.connect(out)) as db:
                self.assertEqual(db.execute('pragma quick_check').fetchone()[0],'ok')
                dims=int(db.execute("select value from knowledge_meta where key='semantic_dimensions'").fetchone()[0]);self.assertGreater(dims,1)
                self.assertGreater(db.execute('select count(*) from knowledge_vector').fetchone()[0],0)
                self.assertGreater(db.execute('select count(*) from knowledge_term').fetchone()[0],0)
                self.assertEqual(db.execute("select count(*) from knowledge_edge where kind='exact_local_href'").fetchone()[0],1)
                self.assertIn(('Heart failure in adults',),db.execute("select distinct title from knowledge_fts where knowledge_fts match ?",('"heart" AND "failure"',)).fetchall())
            with self.assertRaises(ValueError): k.build(src,out,False)
if __name__=='__main__':unittest.main()
