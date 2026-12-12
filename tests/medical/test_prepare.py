import hashlib, importlib.util, json, pathlib, sqlite3, tempfile, unittest
P=pathlib.Path(__file__).resolve().parents[2]/'tools'/'prepare_medical_library.py'
spec=importlib.util.spec_from_file_location('prepare',P); prep=importlib.util.module_from_spec(spec);spec.loader.exec_module(prep)
class PrepareTests(unittest.TestCase):
    def test_couch_conversion(self):
        with tempfile.TemporaryDirectory() as t:
            root=pathlib.Path(t); source=root/'export.json'; target=root/'mono.db'
            def doc(id,deleted=False,dataset='patch_f'):
                return {'_id':id,'dMD':{'dT':'lexi-doc'},'datasetCode':dataset,'deleted':deleted,'content':{'title':'Synthetic Medication','datasetTitle':'Demo','globalId':55,'indexTerms':{'1':['Alias','Alias']},'fields':[{'label':'Methods','tag':'method','content':'<p>20 mg/mL &amp; notes</p><script>DO NOT EXECUTE</script>','children':[{'label':'Finding','content':'<p>Not assessed.</p>'}]}]}}
            source.write_text('\n'.join(json.dumps(x) for x in [doc('1'),doc('2',True),doc('3',dataset='preglac_f'),{'dMD':{'dT':'lexi-media'}}]),encoding='utf8')
            counts=prep.convert(source,target); self.assertEqual(counts['included'],1);self.assertEqual(counts['sections'],2);self.assertEqual(counts['deleted'],1);self.assertEqual(counts['inactive'],1)
            with sqlite3.connect(target) as db:
                rows=db.execute('select label,body,raw_html from library_section order by id').fetchall();self.assertEqual(rows[1][0],'Methods / Finding'); self.assertEqual(rows[0][1],'20 mg/mL & notes');self.assertIn('DO NOT EXECUTE',rows[0][2]);self.assertNotIn('DO NOT EXECUTE',rows[0][1]);self.assertEqual(db.execute('select count(*) from library_term').fetchone()[0],1)
    def test_wal_snapshot_and_original_hashes(self):
        with tempfile.TemporaryDirectory() as t:
            root=pathlib.Path(t);src=root/'source.db';dst=root/'output.db'
            c=sqlite3.connect(src); c.execute('pragma journal_mode=wal');c.execute('pragma wal_autocheckpoint=0');c.execute('create table t(x)');c.execute('insert into t values (7)');c.commit()
            paths=[src,pathlib.Path(str(src)+'-wal')];before=[hashlib.sha256(p.read_bytes()).hexdigest() for p in paths];prep.snapshot(src,dst)
            self.assertEqual(before,[hashlib.sha256(p.read_bytes()).hexdigest() for p in paths]);self.assertFalse(pathlib.Path(str(dst)+'-wal').exists())
            with sqlite3.connect(dst) as d:self.assertEqual(d.execute('select x from t').fetchone()[0],7)
            c.close()
if __name__=='__main__':unittest.main()
