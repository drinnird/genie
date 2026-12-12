package com.geniex.demo.medical

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Html
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import com.geniex.demo.medical.MedicalEvidence.Excerpt
import com.geniex.demo.medical.MedicalEvidence.Reply

/** Only app-private, standalone SQLite snapshots are used. No network or SQL from the model. */
class MedicalLibrary(private val context: Context) {
    private val root = File(context.noBackupFilesDir, "medical_library_v1").apply { mkdirs() }
    companion object {
        const val IV = "trissels-iv-plain.db"
        const val INTERACT = "interact-plain.db"
        const val MONO = "medical-monographs.db"
        const val CALC = "calc-plain.db"
        const val DRUGID = "drugid-plain.db"
        val schemas = linkedMapOf(
            IV to mapOf("compatibility" to setOf("document_id","method","compat_type","drug_1_document_id","drug_2_document_id","drug_1_name","drug_2_name","drug_1_conc","drug_2_conc","drug_1_units","drug_2_units","drug_1_vehicle","drug_2_vehicle","drug_1_manu","drug_2_manu","soln_document_id","soln_name","soln_conc","soln_units","soln_manu"),"document" to setOf("id","title","chapter_id","globalid"),"field" to setOf("id","document_id","fieldtype_id","content")),
            INTERACT to mapOf("generic" to setOf("id","name","global_id","combination"),"brand" to setOf("id","name","generic_id"),"category" to setOf("id","name"),"category_generic_xref" to setOf("category_id","generic_id"),"monograph" to setOf("id","risk","object_id","precipitant_id","severity_id","reliability_id","summary","management","discussion","footnotes","dependencies","filter"),"monograph_generic_exception_xref" to setOf("monograph_id","category_id","generic_id"),"monograph_brand_exception_xref" to setOf("monograph_id","brand_id"),"severity" to setOf("id","severity"),"reliability" to setOf("id","reliability")),
            MONO to mapOf("library_document" to setOf("id","source_key","title","dataset","dataset_title","global_id","modified"),"library_section" to setOf("id","doc_id","label","tag","body","raw_html"),"library_meta" to setOf("key","value"),"library_term" to setOf("doc_id","kind","term")),
            CALC to mapOf("document" to setOf("id","title","chapter_id"),"field" to setOf("id","document_id","fieldtype_id","content")),
            DRUGID to mapOf("drugid_document" to setOf("id","description","generic_global_id"),"drugid_document_index" to setOf("id","side1_clean","side2_clean"),"drugid_document_index_map" to setOf("drugid_document_index_id","drugid_document_id"))
        )
    }
    private val vocabularies = mutableMapOf<String, MedicalNames>()
    private var interactionNames: Pair<List<Map<String,String?>>,List<Map<String,String?>>>? = null
    private fun vocabulary(key:String, load:()->List<String>): MedicalNames = vocabularies.getOrPut(key) { MedicalNames(load()) }
    private fun invalidateNames() { vocabularies.clear(); interactionNames=null }
    fun installed(): List<String> = schemas.keys.filter { File(root,it).isFile }
    fun status(): String = "Medical library: ${installed().size}/${schemas.size} installed\n" + schemas.keys.joinToString("\n") { "${if (it in installed()) "✓" else "—"} $it" }
    private fun open(file: File) = SQLiteDatabase.openDatabase(file.absolutePath,null,SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    private fun <T> db(name: String, action: (SQLiteDatabase)->T): T = open(File(root,name)).use(action)
    private fun rows(db: SQLiteDatabase, sql: String, vararg args: String): List<Map<String,String?>> = db.rawQuery(sql,args).use { c ->
        buildList { while(c.moveToNext()) add(c.columnNames.mapIndexed { i,k -> k to if(c.isNull(i)) null else c.getString(i) }.toMap()) }
    }
    private fun count(db: SQLiteDatabase, sql: String, vararg args: String): Long = db.rawQuery(sql,args).use { if(it.moveToFirst()) it.getLong(0) else 0L }
    fun importFile(uri: Uri): String {
        val name = context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null } ?: error("Cannot identify selected file")
        val expected = schemas[name] ?: error("Unsupported filename: select a prepared .db file")
        val temp = File.createTempFile("incoming_", ".db",root)
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> temp.outputStream().use { out -> input.copyTo(out,1024*1024) } } ?: error("Cannot open selected file")
            require(temp.length() >= 100) { "Database is empty" }
            open(temp).use { d ->
                expected.forEach { (table, cols) ->
                    val actual = rows(d,"PRAGMA table_info($table)").mapNotNull { it["name"] }.toSet()
                    require(actual.containsAll(cols)) { "Schema mismatch: $name / $table" }
                }
                if (name == MONO) require(rows(d,"SELECT value FROM library_meta WHERE key='format'").firstOrNull()?.get("value") == "geniex-medical-v1") { "Unsupported medical export format" }
                require(rows(d,"PRAGMA quick_check(1)").firstOrNull()?.values?.firstOrNull()=="ok") { "Database integrity check failed" }
            }
            // Same-directory atomic move: an unsuccessful import leaves the previous file untouched.
            Files.move(temp.toPath(),File(root,name).toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
            invalidateNames()
            return name
        } finally { temp.delete(); File(temp.path+"-wal").delete(); File(temp.path+"-shm").delete() }
    }
    private fun plain(text: String?): String {
        if(text.isNullOrBlank()) return ""
        if (!text.contains('<')) return text.trim()
        val safe = text.replace(Regex("(?is)<(script|style)\\b[^>]*>.*?</\\1\\s*>"),"")
        return if (Regex("(?i)</?(p|div|br|li|ul|ol|table|tr|td|th|a|span|b|strong|i|em|sup|sub)\\b").containsMatchIn(safe))
            Html.fromHtml(safe.replace(Regex("(?i)</t[dh]>")," | </td>").replace(Regex("(?i)</tr>"),"<br></tr>"),Html.FROM_HTML_MODE_LEGACY).toString().trim() else safe.trim()
    }
    private fun clip(value: String, max: Int=4000): String = if(value.length<=max) value else value.take(max)+"\n[Excerpt shortened; request the source record/section for more.]"
    private fun label(v: String?) = MedicalEvidence.shown(v)
    private fun unavailable(name: String) = Reply("Library required","Import $name using Medical library. No source-based answer was generated.")
    private fun words(question: String): List<String> = MedicalEvidence.norm(question).split(' ').filter { it.length>=3 && it !in setOf("what","which","when","where","about","with","from","does","drug","drugs","medical","tell","please","can","you","the","and","for","are","how","this","that","these","study","studies","explain","compare","compatible","compatibility","interaction","interactions","dose","dosing","side","effects","information","mechanism","research","evidence","site","admixture","syringe","intravenous","solution") }.distinct().take(12)
    fun answer(question: String, state: MedicalConversation.State? = null): Reply {
        val q=MedicalEvidence.norm(question)
        if(q.isBlank()) return Reply("Medical library","Enter a medical question.",direct=true)
        if(q.length>1800) return Reply("Question too long","Ask one focused medical question (up to 1,800 characters).",direct=true)
        if(q in setOf("help","library","medical library","status")) return Reply("Medical library",status()+"\n\nTry a medication, clinical topic, drug interaction, IV compatibility, calculator name, or source record ID.",direct=true)
        val section=Regex("^section (\\d+)$").matchEntire(q)
        if(section!=null) return if(MONO in installed()) monoSection(section.groupValues[1]).copy(direct=true) else unavailable(MONO)
        val ivCompare=Regex("^compare iv records (\\d+) (\\d+)$").matchEntire(q)
        if(ivCompare!=null) return if(IV in installed()) compareIv(ivCompare.groupValues[1],ivCompare.groupValues[2]).copy(direct=true) else unavailable(IV)
        val ivRecord=Regex("^iv record (\\d+)$").matchEntire(q)
        if(ivRecord!=null) return if(IV in installed()) ivById(ivRecord.groupValues[1]).copy(direct=true) else unavailable(IV)
        val interactionRecord=Regex("^interaction record (\\d+)$").matchEntire(q)
        if(interactionRecord!=null) return if(INTERACT in installed()) interactionById(interactionRecord.groupValues[1]) else unavailable(INTERACT)
        val study=MedicalConversation.study(question,state)
        if(study!=null && IV in installed()) {
            val source=ivById(study); val focus=MedicalConversation.studyFocus(question)
            val excerpts=source.excerpts.filter{it.heading in focus}
            return source.copy(summary=if(excerpts.isEmpty()) null else MedicalEvidence.focusedText(excerpts)+"\n\nThe reported findings do not establish the cause or molecular mechanism.",direct=true,topic=state?.topic)
        }
        if(state!=null && MedicalConversation.isStudyFollowup(question) && state.records.any{it.id.startsWith("IV:")} && !Regex("\\b(y site|ysite|admixture|syringe)\\b").containsMatchIn(q)) {
            val ids=state.records.filter{it.id.startsWith("IV:")}.map{it.id.substringAfter(':')}.distinct()
            if(ids.size==1 && IV in installed()) {
                val source=ivById(ids.single()); val focus=MedicalConversation.studyFocus(question)
                return source.copy(summary=source.excerpts.filter{it.heading in focus}.takeIf{it.isNotEmpty()}?.let{MedicalEvidence.focusedText(it)},direct=true,topic=state.topic)
            }
            if(q in setOf("compare these studies","show methods","show references","show citations","why","explain this") || q.contains("study") || q.contains("studies")) return Reply("Which study?","Choose a record ID from the current evidence: "+ids.joinToString()+". Example: IV record "+ids.first(),direct=true,topic=state.topic)
        }
        // Toxicology has priority over routine dose matching and compatibility keywords.
        if(MedicalConversation.sectionIntent(q)=="tox") return if(MONO in installed()) monographs(question, state) else Reply("Toxicology source unavailable","For a suspected overdose or poisoning, seek urgent poison-center/emergency advice; do not wait for symptoms. Import $MONO for local evidence.",direct=true)
        if(Regex("\\b(y site|ysite|iv compatibility|intravenous compatibility|compatib\\w*|admixture|admix|syringe|soln|iv stability)\\b").containsMatchIn(q)) return if(IV in installed()) iv(question) else unavailable(IV)
        if(Regex("\\b(interaction|interactions|interact|interacts|drug drug)\\b").containsMatchIn(q)) return if(INTERACT in installed()) interactions(question) else unavailable(INTERACT)
        if(q.startsWith("pill imprint ") || q.startsWith("imprint ")) return if(DRUGID in installed()) imprint(question.substringAfter("imprint ","").trim()).copy(direct=true) else unavailable(DRUGID)
        val calc=MedicalConversation.calcTerm(question)
        if(calc!=null) return if(CALC in installed()) calculator(calc).copy(direct=true) else unavailable(CALC)
        return if(MONO in installed()) monographs(question,state) else unavailable(MONO)
    }
    private val ivFields = linkedMapOf("59" to "Containers","2534" to "Storage conditions","2535" to "Study period","84" to "Methods","2536" to "Physical compatibility","2537" to "Chemical stability","724" to "Notes","94" to "Citations")
    private fun ivFacts(db: SQLiteDatabase,r: Map<String,String?>, prefetched: List<Map<String,String?>>? = null): Pair<Map<String,String?>,List<Excerpt>> {
        val id=r["document_id"] ?: error("Missing IV document ID")
        val facts=linkedMapOf<String,String?>()
        facts["Method"]=r["method"]; facts["Raw classification code"]=r["compat_type"]
        for (i in 1..2) {
            val name=r["drug_${i}_name"] ?: "Drug $i"
            if(i==2 && r["drug_2_name"].isNullOrBlank()) continue
            val c=r["drug_${i}_conc"]; val u=r["drug_${i}_units"]
            facts["$name concentration"]=if(c.isNullOrBlank()) null else "$c ${u ?: "(units not provided)"}"
            facts["$name vehicle"]=r["drug_${i}_vehicle"]
            facts["$name manufacturer"]=r["drug_${i}_manu"]
        }
        if(!r["soln_name"].isNullOrBlank()) {
            facts["Solution"]=r["soln_name"];facts["Solution amount/concentration"]=listOfNotNull(r["soln_conc"],r["soln_units"]).joinToString(" ").ifBlank { null };facts["Solution manufacturer"]=r["soln_manu"]
        }
        val fieldRows=prefetched ?: rows(db,"SELECT id,fieldtype_id,content FROM field WHERE document_id=? AND fieldtype_id IN (59,2534,2535,84,2536,2537,724,94) ORDER BY id",id)
        val excerpts=mutableListOf<Excerpt>()
        for ((ft,heading) in ivFields) {
            val matching=fieldRows.filter{it["fieldtype_id"]==ft}.map { plain(it["content"]) }.filter { it.isNotBlank() }
            facts[heading]=matching.takeIf{it.isNotEmpty()}?.joinToString("\n")
            matching.forEach { excerpts.add(Excerpt("IV:$id",heading,clip(it))) }
        }
        return facts to excerpts
    }
    private fun compareIv(a:String,b:String): Reply = db(IV) { d ->
        if(a==b) return@db Reply("IV comparison","Enter two distinct record IDs.")
        val ra=rows(d,"SELECT * FROM compatibility WHERE document_id=?",a).singleOrNull()
        val rb=rows(d,"SELECT * FROM compatibility WHERE document_id=?",b).singleOrNull()
        if(ra==null||rb==null) return@db Reply("IV comparison","One or both record IDs not found.")
        val (fa,ea)=ivFacts(d,ra); val (fb,eb)=ivFacts(d,rb)
        val keySet = fa.keys.union(fb.keys)
        val left=keySet.associateWith { fa[it] }; val right=keySet.associateWith { fb[it] }
        val samePair=setOf(ra["drug_1_document_id"],ra["drug_2_document_id"],ra["soln_document_id"])==setOf(rb["drug_1_document_id"],rb["drug_2_document_id"],rb["soln_document_id"])
        val text=buildString {
            append("**Record $a → record $b**\n\n")
            if(!samePair || ra["method"]!=rb["method"]) append("Different linked drug/solution identities or methods. Do not combine these findings into one compatibility conclusion.\n\n")
            MedicalEvidence.comparison(left,right).forEach { append("• ${clip(it,1800)}\n\n") }
            append("Reported differences do not establish causation. An unassessed chemical outcome is not evidence of stability. Source records may summarize experiments or manufacturer guidance, not full papers.\n\nInspect: `IV record $a` and `IV record $b`.")
        }
        Reply("Verified IV record comparison",text,ea+eb,null)
    }
    private fun ivById(id:String): Reply = db(IV) { d ->
        val r=rows(d,"SELECT * FROM compatibility WHERE document_id=?",id).singleOrNull() ?: return@db Reply("IV record","Record $id not found in the installed database.")
        val (facts,excerpts)=ivFacts(d,r)
        Reply("IV source record $id",facts.entries.joinToString("\n\n") { "**${it.key}:** ${label(it.value)}" }+"\n\nSource: $IV, document $id. Experimental results only; not an administration recommendation.",excerpts,"IV record $id")
    }
    private fun iv(question: String): Reply = db(IV) { d ->
        val drugNames=vocabulary("iv-drugs") { rows(d,"SELECT DISTINCT drug_1_name AS name FROM compatibility WHERE drug_1_name IS NOT NULL UNION SELECT DISTINCT drug_2_name FROM compatibility WHERE drug_2_name IS NOT NULL").mapNotNull{it["name"]} }
        val solutions=vocabulary("iv-solutions") { rows(d,"SELECT DISTINCT soln_name AS name FROM compatibility WHERE soln_name IS NOT NULL").mapNotNull{it["name"]} }
        val drugs=drugNames.exact(question); val sol=solutions.exact(question)
        val q=MedicalEvidence.norm(question)
        val methods=buildList { if(Regex("\\b(y site|ysite)\\b").containsMatchIn(q)) add("Ysite"); if(Regex("\\b(admixture|admix)\\b").containsMatchIn(q)) add("Admix"); if(Regex("\\b(syringe|syr)\\b").containsMatchIn(q)) add("Syr"); if(Regex("\\b(solution|soln)\\b").containsMatchIn(q)) add("Soln") }
        if (methods.size>1) return@db Reply("IV search","Specify one method at a time: Y-site, admixture, syringe, or solution.")
        val solutionMode=methods.singleOrNull()=="Soln" || (drugs.size==1 && sol.size==1)
        if ((!solutionMode && (drugs.size!=2 || sol.isNotEmpty())) || (solutionMode && (drugs.size!=1 || sol.size!=1))) {
            val candidates=(drugs+sol+drugNames.ranked(question,words(question))+solutions.ranked(question,words(question))).distinct()
            return@db Reply("Confirm medication identities", "Use two exact medication names (or one drug and one exact solution). Salts and combination products are not automatically substituted.\n\n"+if(candidates.isEmpty()) "No candidate names found." else candidates.joinToString("\n") { "• $it" })
        }
        val a=drugs[0]; val b=if(solutionMode) sol[0] else drugs[1]
        val method=if(solutionMode) "Soln" else methods.singleOrNull()
        if (solutionMode && methods.singleOrNull()!=null && methods.singleOrNull()!="Soln") return@db Reply("IV search","Use the solution method for a drug–solution query.")
        val predicate=if(solutionMode) "drug_1_name=? COLLATE NOCASE AND soln_name=? COLLATE NOCASE AND drug_2_document_id IS NULL" else "((drug_1_name=? COLLATE NOCASE AND drug_2_name=? COLLATE NOCASE) OR (drug_1_name=? COLLATE NOCASE AND drug_2_name=? COLLATE NOCASE))"
        val args=(if(solutionMode) listOf(a,b) else listOf(a,b,b,a)) + listOfNotNull(method)
        val where=predicate+(if(method!=null) " AND method=?" else "")
        val counts=rows(d,"SELECT method,compat_type,COUNT(*) AS n FROM compatibility WHERE $where GROUP BY method,compat_type ORDER BY method,compat_type",*args.toTypedArray())
        val total=counts.sumOf{it["n"]?.toLongOrNull() ?: 0L}
        if(total==0L) return@db Reply("No IV evidence found","No matching records for $a and $b${method?.let{" ($it)"}?:""}. Absence of a match does not establish compatibility or safety.")
        val resultRows=rows(d,"SELECT * FROM compatibility WHERE $where ORDER BY CASE compat_type WHEN 'I' THEN 0 WHEN 'U' THEN 1 WHEN 'C' THEN 2 ELSE 3 END,document_id LIMIT 20",*args.toTypedArray())
        val recordIds=resultRows.mapNotNull{it["document_id"]}.distinct()
        val grouped=if(recordIds.isEmpty()) emptyMap() else rows(d,"SELECT document_id,id,fieldtype_id,content FROM field WHERE document_id IN (${recordIds.joinToString(","){"?"}}) AND fieldtype_id IN (59,2534,2535,84,2536,2537,724,94) ORDER BY document_id,id",*recordIds.toTypedArray()).groupBy{it["document_id"]}
        val allExcerpts=mutableListOf<Excerpt>(); val facts=mutableListOf<Pair<String,Map<String,String?>>>()
        val text=buildString {
            append("**$a — $b**\n\n$total matching result records; records are not independent publications.\n")
            counts.forEach { append("\n• ${label(it["method"])} / raw code ${label(it["compat_type"])}: ${it["n"]}") }
            append("\n\nSource classifications are not a vote. Experimental conditions differ; no patient-specific compatibility decision is made.\n")
            if(total>resultRows.size) append("\nShowing ${resultRows.size} of $total records, prioritizing I/U codes. Narrow the method or inspect a source by ID.\n")
            for(r in resultRows) {
                val id=r["document_id"] ?: continue; val (f,e)=ivFacts(d,r,grouped[id].orEmpty()); facts.add(id to f); allExcerpts.addAll(e)
                append("\n\n**IV record $id**\n")
                f.forEach { (k,v) -> append("\n• $k: ${clip(label(v), if(k=="Methods"||k=="Notes") 700 else 1000)}") }
                append("\nInspect full text: `IV record $id`.")
            }
            val pair = facts.firstNotNullOfOrNull { aFact -> facts.firstOrNull { bFact -> aFact.first != bFact.first && aFact.second["Method"] == bFact.second["Method"] && aFact.second["Raw classification code"] != bFact.second["Raw classification code"] }?.let { aFact to it } }
                ?: facts.firstOrNull()?.let { aFact -> facts.drop(1).firstOrNull { it.second["Method"] == aFact.second["Method"] }?.let { aFact to it } }
            if(pair!=null) {
                val (id1,f1)=pair.first; val (id2,f2)=pair.second
                append("\n\n**Verified comparison: records $id1 and $id2**\n")
                val keys=f1.keys.filter { it.endsWith("concentration")||it.endsWith("vehicle")||it.endsWith("manufacturer")||it in setOf("Solution","Containers","Study period","Storage conditions","Physical compatibility","Chemical stability","Methods") }
                MedicalEvidence.comparison(f1.filterKeys{it in keys},f2.filterKeys{it in keys}).forEach { append("\n• ${clip(it,400)}") }
                append("\n\nThese reported differences do not establish causation. Physical and chemical findings must be interpreted separately.")
            }
        }
        val summary=buildString {
            append("**$a — $b**\n\n$total matching result records. ")
            val sources=allExcerpts.filter{it.heading=="Citations"}.map{MedicalEvidence.norm(it.body)}.distinct()
            append("${sources.size} distinct cited source texts among ${resultRows.size} displayed records.\n\n")
            counts.forEach{append("• ${label(it["method"])} / source code ${label(it["compat_type"])}: ${it["n"]}\n")}
            append("\nExperimental conditions differ. Counts are not a vote or a patient-specific administration recommendation.\n\n")
            facts.forEach{(id,f)->
                val conditions=f.filterKeys{it.endsWith("concentration")||it.endsWith("vehicle")||it=="Solution"}.entries.joinToString("; "){"${it.key}: ${label(it.value)}"}
                append("**Record $id — ${label(f["Raw classification code"])}**\n$conditions\n")
            }
            append("\nExpand source evidence for findings, methods and citations; ask about a study author or record ID.")
            if(total>resultRows.size) append(" Only ${resultRows.size} records loaded; refine the search.")
        }
        Reply("IV source evidence",text,allExcerpts,"${method ?: "IV compatibility"} $a and $b",summary=summary,topic="$a and $b",direct=true,actions=recordIds.take(5).map{"IV record $it"})
    }
    private fun interactions(question:String): Reply = db(INTERACT) { d ->
        val (generics,brands)=interactionNames ?: (rows(d,"SELECT id,name,combination FROM generic WHERE name IS NOT NULL") to rows(d,"SELECT id,name,generic_id FROM brand WHERE name IS NOT NULL")).also{interactionNames=it}
        val names=vocabulary("interaction") {generics.mapNotNull{it["name"]}+brands.mapNotNull{it["name"]}}
        val matches=names.exact(question)
        if(matches.size!=2) return@db Reply("Confirm medication names","Use exactly two stored generic or brand names.\n"+names.ranked(question,words(question)).joinToString("\n"))
        val ids=matches.map { n -> (generics.filter{it["name"]==n}.mapNotNull{it["id"]}+brands.filter{it["name"]==n}.mapNotNull{it["generic_id"]}).distinct() }
        if(ids.any{it.size!=1}||ids[0]==ids[1]) return@db Reply("Ambiguous medication identity","Choose two unambiguous generic names. No interaction decision made.")
        val g1=ids[0][0]; val g2=ids[1][0]
        if(generics.any{it["id"] in listOf(g1,g2)&&it["combination"]!="0"}) return@db Reply("Combination product","Combination-ingredient expansion is not validated. Search each confirmed ingredient separately.")
        val sql="""SELECT DISTINCT m.*,s.severity,r.reliability,o.name AS object_name,p.name AS precipitant_name
            FROM monograph m JOIN category_generic_xref a ON a.category_id=m.object_id JOIN category_generic_xref b ON b.category_id=m.precipitant_id
            LEFT JOIN severity s ON s.id=m.severity_id LEFT JOIN reliability r ON r.id=m.reliability_id JOIN category o ON o.id=m.object_id JOIN category p ON p.id=m.precipitant_id
            WHERE (a.generic_id=? AND b.generic_id=?) OR (a.generic_id=? AND b.generic_id=?) ORDER BY m.risk DESC,m.id"""
        val found=rows(d,sql,g1,g2,g2,g1)
        if(found.isEmpty()) return@db Reply("No interaction candidates","No category-based monograph matched ${matches.joinToString(" and ")}. This is not proof that the drugs are safe together.")
        val excerpts=mutableListOf<Excerpt>()
        val memberships=rows(d,"SELECT generic_id,category_id FROM category_generic_xref WHERE generic_id IN (?,?)",g1,g2)
        val brief=mutableListOf<String>()
        val text=buildString {
            append("**${matches.joinToString(" — ")}**\n\n${found.size} category-matched candidate records. Raw risk codes retained; dependency logic and brand exceptions are not clinically validated. Do not treat this as a completed interaction screen.\n")
            if(found.size>20) append("Showing first 20 candidates.\n")
            found.take(20).forEach { m ->
                val id=m["id"]!!; val exceptions=rows(d,"SELECT category_id,generic_id FROM monograph_generic_exception_xref WHERE monograph_id=? AND generic_id IN (?,?)",id,g1,g2)
                fun member(g:String,c:String?)=memberships.any { it["generic_id"]==g&&it["category_id"]==c }
                fun excluded(g:String,c:String?)=exceptions.any{it["generic_id"]==g&&it["category_id"]==c}
                val orientations=listOf(g1 to g2,g2 to g1).filter { (a,b)->member(a,m["object_id"])&&member(b,m["precipitant_id"]) }
                val applicable=orientations.any { (a,b)-> !excluded(a,m["object_id"])&&!excluded(b,m["precipitant_id"]) }
                append("\n\n**Interaction record $id**\nObject category: ${label(m["object_name"])}\nPrecipitant category: ${label(m["precipitant_name"])}\nRaw risk: ${label(m["risk"])}; severity: ${label(m["severity"])}; reliability: ${label(m["reliability"])}\n")
                if(applicable) brief.add("**Record $id — ${label(m["severity"])} / reliability ${label(m["reliability"])}**\n${clip(plain(m["summary"]),1000)}\n\n${clip(plain(m["management"]),1800)}")
                if(!applicable) append("Generic exception applies in every matched orientation. Record retained for audit, not an applicable interaction determination.\n")
                if(!m["dependencies"].isNullOrBlank() || m["filter"]!="0") append("Unresolved source dependency/filter: ${clip(plain(m["dependencies"]),800)}\n")
                for(k in listOf("summary","management","discussion","footnotes")) {
                    val body=plain(m[k]); if(body.isBlank()) continue
                    append("\n**$k:** ${clip(body,2000)}\n")
                    if(applicable && k in listOf("summary","discussion")) excerpts.add(Excerpt("Interaction:$id",k,clip(body)))
                }
            }
        }
        Reply("Interaction source candidates",text,excerpts,"interaction ${matches.joinToString(" and ")}",summary="**${matches.joinToString(" — ")}**\n\n${found.size} category matches; ${brief.size} displayed non-excluded candidates. Dependency logic and brand exceptions are not clinically validated. Not a completed interaction screen.\n\n"+brief.joinToString("\n\n").ifBlank{"All displayed candidates excluded; not proof of safety."},topic=matches.joinToString(" and "),direct=true)
    }
    private fun monoSection(id:String): Reply = db(MONO) { d ->
        val r=rows(d,"SELECT s.body,s.label,d.title,d.source_key,d.dataset_title FROM library_section s JOIN library_document d ON d.id=s.doc_id WHERE s.id=?",id).singleOrNull() ?: return@db Reply("Medical section","Section $id not found.")
        val body=r["body"].orEmpty(); Reply("${label(r["title"])} — ${label(r["label"])}","Source: ${label(r["dataset_title"])} / ${label(r["source_key"])} / section $id\n\n${clip(body,32000)}",listOf(Excerpt("Section:$id",label(r["label"]),clip(body))),null,topic=r["title"],direct=true)
    }
    private fun interactionById(id:String): Reply = db(INTERACT) { d ->
        val r=rows(d,"SELECT * FROM monograph WHERE id=?",id).singleOrNull() ?: return@db Reply("Interaction record","Record not found.",direct=true)
        Reply("Interaction record $id","Source record only; applicability and exceptions not evaluated.\n\n"+listOf("summary","management","discussion","footnotes","dependencies").joinToString("\n\n"){"**$it**\n${plain(r[it])}"},direct=true)
    }
    private fun monographs(question:String,state:MedicalConversation.State?=null): Reply = db(MONO) { d ->
        val q=MedicalEvidence.norm(question); val terms=words(question)
        val names=vocabulary("monographs") {rows(d,"SELECT DISTINCT title FROM library_document WHERE dataset!='preglac_f'").mapNotNull{it["title"]}}
        var exact=names.exact(question)
        if(exact.isEmpty() && state?.topic!=null && state.records.any{it.id.startsWith("Section:")} && MedicalConversation.usePreviousMedication(question)) exact=names.exact(state.topic)
        if(exact.isEmpty()) {
            val rank=names.ranked(question,terms)
            val indexMatches=terms.take(5).flatMap { word -> rows(d,"SELECT DISTINCT d.title FROM library_term t JOIN library_document d ON d.id=t.doc_id WHERE t.term=? COLLATE NOCASE AND d.dataset!='preglac_f' LIMIT 8",word).mapNotNull{it["title"]} }
            val c=(rank+indexMatches).distinct().take(15)
            return@db Reply("Select a medical topic",(if(MedicalConversation.sectionIntent(q)=="tox") "Suspected overdose or poisoning requires urgent poison-center/emergency advice; do not wait for symptoms. No toxicology source has been resolved.\n\n" else "")+(if(c.isEmpty()) "No exact title or candidate found. No answer generated from model memory." else "Choose a stored topic:\n\n"+c.joinToString("\n"){"• $it"}),direct=true,actions=c.take(5).map{if(MedicalConversation.sectionIntent(q)=="tox") "$it toxicology" else it})
        }
        if(exact.size>1) {
            // Explicit named concepts can be independently retrieved for educational questions.
            // Never combine into a patient-specific treatment or dose recommendation.
            val educational=q.startsWith("explain ") || q.startsWith("how ") || q.startsWith("why ")
            val lowRisk=MedicalConversation.sectionIntent(q) !in setOf("tox","dos","administration","contraindication","warning") && !Regex("\\b(patient|my|me|should i|give|take|dose|dosing|treat|safe)\\b").containsMatchIn(q)
            return@db Reply("Related medical topics","Multiple topics matched:\n"+exact.joinToString("\n")+"\nChoose a topic to inspect. Independent sources do not establish a causal or treatment relationship.",direct=true,actions=exact.take(5),tools=if(educational && lowRisk) exact.take(3) else emptyList())
        }
        val title=exact.single(); val intent=MedicalConversation.sectionIntent(q)
        val pediatric=Regex("\\b(pediatric|child|children|neonatal|neonate|infant)\\b").containsMatchIn(q)
        val docs=rows(d,"SELECT id,source_key,dataset,dataset_title,modified FROM library_document WHERE title=? COLLATE NOCASE AND dataset!='preglac_f' ORDER BY CASE dataset WHEN 'patch_f' THEN 0 WHEN 'pdh_f' THEN 1 ELSE 2 END,id LIMIT 12",title)
        val ordered=if(pediatric) docs.sortedBy{if(it["dataset"]=="pdh_f") 0 else 1} else docs
        val excerpts=mutableListOf<Excerpt>(); val details=StringBuilder("**$title**\n\nLocal source excerpts; verify edition, population and applicability.\n")
        val seen=mutableSetOf<String>(); var linked=false
        for(doc in ordered.take(6)) {
            // Rank labels first; do not materialize every long body or raw HTML.
            val sections=rows(d,"SELECT id,label,tag FROM library_section WHERE doc_id=? ORDER BY id",doc["id"]!!)
            val hints=if(intent=="tox") setOf("toxicology") else if(intent!=null) setOf(intent) else emptySet()
            val ranked=sections.filter{!MedicalConversation.metadata(it["label"].orEmpty())}.map { r ->
                val l=MedicalEvidence.norm(r["label"].orEmpty())
                val score=if(hints.isNotEmpty()) hints.count{l.contains(it)}*100 else when{l.contains("the basics")||l.contains("overview") -> 100;l.contains("mechanism")||l.contains("labeled indications")||l.contains("pharmacologic category") -> 80;else-> terms.count{MedicalEvidence.mentions(l,it)}*10+1}
                r to score
            }.filter{it.second>0}.sortedByDescending{it.second}.take(if(intent==null) 3 else 4).map{it.first}
            if(ranked.isEmpty()) continue
            val ids=ranked.mapNotNull{it["id"]}
            val bodies=rows(d,"SELECT id,body${if(intent=="tox") ",raw_html" else ""} FROM library_section WHERE id IN (${ids.joinToString(","){"?"}})",*ids.toTypedArray()).associateBy{it["id"]}
            for(r in ranked) {
                val id=r["id"]!!; val b=bodies[id] ?: continue; val body=b["body"].orEmpty(); val heading=label(r["label"])
                if(body.isBlank() || !seen.add(body.trim())) continue
                if(intent=="tox" && (MedicalEvidence.norm(body).removePrefix("toxicology").trim()==MedicalEvidence.norm(title) || body.length<40)) {
                    val hrefs=Regex("(?i)href\\s*=\\s*['\"]([^'\"]+)['\"]").findAll(b["raw_html"].orEmpty()).map{it.groupValues[1]}.distinct().take(8).toList()
                    details.append("\n**$heading [Section:$id]**\n$body\n")
                    // Only exact stored source keys, never arbitrary URLs or fuzzy link guesses.
                    for(href in hrefs) {
                        val key=href.removePrefix("#")
                        val target=rows(d,"SELECT id,title,source_key FROM library_document WHERE source_key=? AND dataset!='preglac_f' LIMIT 2",key).singleOrNull() ?: continue
                        val linkedSections=rows(d,"SELECT id,label,body FROM library_section WHERE doc_id=? AND lower(label) LIKE '%toxicology%' LIMIT 4",target["id"]!!)
                        for(ls in linkedSections) {
                            val lb=ls["body"].orEmpty(); if(lb.length<80 || !seen.add(lb.trim())) continue
                            linked=true; excerpts.add(Excerpt("Section:${ls["id"]}",label(ls["label"]),clip(lb,4000)))
                            details.append("\nLinked source ${target["source_key"]}, section ${ls["id"]}:\n${clip(lb,4000)}\n")
                        }
                    }
                    if(!linked) details.append("Unresolved toxicology cross-reference; substantive linked content not available through a verified local link.\n")
                    continue
                }
                excerpts.add(Excerpt("Section:$id",heading,clip(body,4000)))
                details.append("\n**${label(doc["dataset_title"])} — ${label(doc["source_key"])}**\nModified: ${label(doc["modified"])}\n**$heading [Section:$id]**\n${clip(body,6000)}\nFull section: `section $id`.\n")
            }
            if(excerpts.size>=6) break
        }
        val guidance=if(intent=="tox") "For a suspected actual overdose or poisoning, seek urgent poison-center/emergency advice; do not wait for symptoms. In the US: Poison Control 1-800-222-1222; call 911 for collapse, seizure, breathing difficulty or inability to awaken.\n\n" else ""
        if(excerpts.isEmpty()) return@db Reply("Medical reference",guidance+details.toString()+"\nNo substantive matching section was retrieved. No routine dosing substituted.",direct=true,topic=title)
        val usable=MedicalEvidence.useful(excerpts).take(8)
        val summary=guidance+"**$title**\n\n"+MedicalEvidence.focusedText(usable.take(if(intent==null) 1 else 2))
        Reply("Medical reference",guidance+details.toString(),usable,question,summary=summary,topic=title,direct=intent!=null || usable.size<=1,actions=usable.take(4).map{"section ${it.id.substringAfter(':')}"})
    }
    private fun imprint(value:String): Reply = db(DRUGID) { d ->
        val imprint=value.uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9]"),"")
        if(imprint.length !in 1..40) return@db Reply("Pill identification","Enter one exact imprint; example: pill imprint ABC.")
        val r=rows(d,"SELECT DISTINCT x.id,x.description FROM drugid_document_index i JOIN drugid_document_index_map m ON m.drugid_document_index_id=i.id JOIN drugid_document x ON x.id=m.drugid_document_id WHERE upper(i.side1_clean)=? OR upper(i.side2_clean)=? ORDER BY x.id LIMIT 51",imprint,imprint)
        Reply("Pill identification candidates","${if(r.size>50) "More than 50" else r.size.toString()} candidate records. Imprints alone cannot establish identity; verify appearance, packaging and pharmacist confirmation before use.\n\n"+r.take(50).joinToString("\n\n"){"[DrugID:${it["id"]}] ${clip(plain(it["description"]),1000)}"})
    }
    private fun calculator(value:String): Reply = db(CALC) { d ->
        val term=value.trim(); if(term.isBlank()) return@db Reply("Calculator reference","Enter a calculator name. Execution of database scripts is not enabled.")
        val docs=rows(d,"SELECT id,title FROM document WHERE chapter_id=11763 AND instr(lower(title),?)>0 ORDER BY title LIMIT 15",term.lowercase(Locale.ROOT))
        Reply("Calculator references","Reference-only. No embedded scripts are executed and no patient-specific calculation is performed.\n\n"+docs.joinToString("\n\n") { doc -> val id=doc["id"]!!; val fields=rows(d,"SELECT fieldtype_id,content FROM field WHERE document_id=? AND fieldtype_id IN (2462,94,2578,12) ORDER BY id",id); "**${doc["title"]} [Calc:$id]**\n"+fields.joinToString("\n\n") { f -> clip(plain(f["content"]),1500) } }.ifBlank { "No matching calculator title." })
    }
}
