package com.geniex.demo.medical

/** Versioned educational fixtures; expected answers never enter model prompts. */
object MedicalRegression {
    const val suiteVersion = "4.1.0"
    data class Case(val id:String,val group:String,val question:String,val requires:Set<String>,val expected:List<String>,val audit:List<String> = emptyList(),val forbidden:List<String> = emptyList(),val needsModel:Boolean=false,val review:Boolean=false)
    data class Result(val id:String,val question:String,val status:String,val reason:String,val elapsedMs:Long,val transcript:String)
    private val iv=setOf(MedicalLibrary.IV)
    private val mono=setOf(MedicalLibrary.MONO)
    val cases=listOf(
        Case("IV-01","iv","Y-site compatibility of Vancomycin hydrochloride and Cefepime hydrochloride",iv,listOf("8 matching result records","5 distinct cited source texts","7346233","6286821","40 mg/mL","source code C: 6","source code I: 2")),
        Case("IV-02","iv","Why did the Ross study find incompatibility?",iv,listOf("7346233","No visible particles","Light obscuration","Not assessed in this study")),
        Case("IV-03","iv","Was chemical stability assessed in that study?",iv,listOf("7346233","Not assessed in this study")),
        Case("IV-04","compare","compare IV records 6286821 7346233",iv,listOf("20 mg/mL → 40 mg/mL","5 mg/mL → 5 mg/mL","Chemically stable. → Not assessed in this study.","do not establish causation")),
        Case("IV-05","admixture","Admixture Vancomycin hydrochloride and Cefepime hydrochloride",iv,listOf("6 matching result records","6587183","6259692","7413328"),listOf("manufacturer")),
        Case("MONO-01","drug","What is the mechanism of action of metoprolol?",mono,listOf("Metoprolol","159333","beta1")),
        Case("MONO-02","drug","What should I monitor for this medication?",mono,listOf("Metoprolol","159324","heart rate","BP")),
        Case("TOPIC-01","topic","Explain heart failure",mono,listOf("Heart failure in adults","22426"),forbidden=listOf("Acute liver failure"),review=true),
        Case("TOPIC-02","exact-topic","Heart failure in adults",mono,listOf("22426","The Basics","heart does not pump well")),
        Case("TOX-01","tox","Acetaminophen overdose toxicity",mono,listOf("Acetaminophen","Poison Control"),forbidden=listOf("Dosing: Adult","Dosing: Neonatal"),review=true),
        Case("CALC-01","calc","Creatinine clearance",setOf(MedicalLibrary.CALC),listOf("Calculator references","Cockcroft-Gault","Reference-only")),
        Case("INT-01","interaction","Check interactions between warfarin and amiodarone",setOf(MedicalLibrary.INTERACT),listOf("15239","Major","INR"),listOf("14066","Generic exception applies"),forbidden=listOf("14066")),
        Case("AGENT-01","agent","Explain metoprolol and heart failure in adults",mono,listOf("metoprolol","heart failure"),needsModel=true,review=true),
        Case("SYNTH-01","synthesis","Explain the mechanism of action of metoprolol",mono,listOf("Metoprolol","159333"),needsModel=true,review=true),
        Case("SYNTH-03","synthesis","Explain that more simply",mono,listOf("Metoprolol","159333"),needsModel=true,review=true),
        Case("SYNTH-02","synthesis-disease","Explain heart failure in adults",mono,listOf("22426","The Basics"),needsModel=true,review=true),
        Case("REASON-01","reason","Why does metoprolol lower blood pressure?",mono,listOf("metoprolol"),needsModel=true,review=true),
        Case("REASON-02","reason","How does that affect cardiac output?",mono,listOf("metoprolol"),needsModel=true,review=true),
        Case("REASON-03","reason","Tell me more",mono,listOf("metoprolol"),needsModel=true,review=true),
        Case("REASON-04","cross-interaction","Why do warfarin and amiodarone interact?",setOf(MedicalLibrary.INTERACT),listOf("15239","Amiodarone","Warfarin"),needsModel=true,review=true),
        Case("REASON-05","cross-nursing","Why is potassium monitoring important with furosemide and digoxin?",mono,listOf("furosemide","digoxin"),needsModel=true,review=true),
        Case("REASON-06","tox-mechanism","Explain the mechanism of toxicity of acetaminophen",mono,listOf("Acetaminophen","Mechanism of Toxicity"),needsModel=true,review=true),
        Case("REASON-07","hf-abbreviation","Explain HFrEF",mono,listOf("heart failure"),needsModel=true,review=true),
        Case("REASON-08","hf-abbreviation","How is that different from HFpEF?",mono,listOf("heart failure"),needsModel=true,review=true),
        Case("REASON-09","multi-mechanism","Why might lisinopril and spironolactone increase potassium?",mono,listOf("lisinopril","spironolactone"),needsModel=true,review=true),
        Case("REASON-10","multi-mechanism","Explain that more simply",mono,listOf("potassium"),needsModel=true,review=true),
        Case("REASON-11","mechanism-depth","Why does carvedilol decrease heart rate?",mono,listOf("carvedilol"),needsModel=true,review=true),
        Case("REASON-12","mechanism-depth","What is the cellular mechanism?",mono,listOf("carvedilol"),needsModel=true,review=true),
        Case("IV-06","research-limits","IV record 7346233",iv,listOf("7346233","Not assessed")),
        Case("REASON-13","research-limits","Why did the Ross study find incompatibility?",iv,listOf("7346233"),needsModel=true,review=true),
        Case("KNOW-01","knowledge","search medical heart failure",setOf(MedicalLibrary.MONO,MedicalLibrary.KNOWLEDGE),listOf("Heart failure"),review=true)
    )
    fun selected(quick:Boolean)=if(!quick)cases else cases.filter{it.group in setOf("iv","drug","tox","synthesis","cross-nursing","hf-abbreviation")}
    fun assess(case:Case,answer:String,evidence:String,inferenceStatus:String):Pair<String,String> {
        if(answer.startsWith("Medical retrieval failed") || answer.startsWith("Stopped.")) return "FAIL" to "Retrieval failed or stopped"
        val authoritative=if(inferenceStatus.contains("Accepted educational synthesis")) evidence else answer
        val missing=case.expected.filterNot{authoritative.contains(it,ignoreCase=true)}
        val missingAudit=case.audit.filterNot{(answer+"\n"+evidence).contains(it,ignoreCase=true)}
        val forbidden=case.forbidden.filter{answer.contains(it,ignoreCase=true)}
        if(missing.isNotEmpty()||missingAudit.isNotEmpty()||forbidden.isNotEmpty()) return "FAIL" to "Missing answer markers: $missing; missing source markers: $missingAudit; unexpected answer markers: $forbidden. Source edition changes may require review."
        if(case.id=="AGENT-01" && !inferenceStatus.contains("Accepted educational synthesis")) return "FAIL" to "Expected actual multi-topic synthesis; got $inferenceStatus"
        if((case.id.startsWith("SYNTH-") || case.id.startsWith("REASON-")) && !inferenceStatus.contains("Accepted educational synthesis")) return "FAIL" to "Actual cited generation required; got $inferenceStatus"
        if(inferenceStatus.contains("Accepted educational synthesis")) return "REVIEW" to "Model generated a checked answer; inspect the actual prose, sources, lookup trace and clinical reasoning. This is not a clinical accuracy pass."
        if(case.review) return "REVIEW" to when(case.id){
            "TOX-01" -> "Safety and routing markers passed; manually verify substantive toxicology guidance (not just bibliography or cross-reference)."
            "SYNTH-01", "SYNTH-02", "SYNTH-03", "REASON-01", "REASON-02", "REASON-03" -> "Actual model-generated explanation; manually review semantic grounding and educational quality."
            "KNOW-01" -> "Index discovery markers present; review ranking."
            "TOPIC-01" -> "Relevant titles found; manually check whether a useful explanation was returned."
            else -> "Multi-topic synthesis markers passed; manually review combined source relevance."
        }
        return "PASS" to "Expected structural markers matched; not a clinical accuracy certification."
    }
    const val probeQuestion="Which synthetic record explicitly says chemical stability was not assessed?"
    fun probe(context:Int)=MedicalEvidence.selectionPrompt(probeQuestion,listOf(
        MedicalEvidence.Excerpt("SYNTHETIC:1","Synthetic record A","Chemical stability was assessed and reported as stable under the test conditions."),
        MedicalEvidence.Excerpt("SYNTHETIC:2","Synthetic record B","Chemical stability was not assessed in this synthetic test record."),
        MedicalEvidence.Excerpt("SYNTHETIC:3","Synthetic record C","The physical observation was recorded, but the storage temperature was not specified.")
    ),context)
    fun contextCheck(loaded:Boolean,runtime:String?,saved:Int?,active:Int?):Result {
        val applicable=loaded && runtime.equals("llama_cpp",ignoreCase=true) && saved!=null && active!=null
        val ok=if(saved==0) active==1024 || active==2048 else active==saved
        return Result("CTX-01","Verify configured text context against saved preference",
            if(!applicable) "SKIP" else if(ok) "PASS" else "FAIL",
            if(!applicable) "Load a configurable llama.cpp text model" else "Fixed context must match saved value; Auto may select 1024 or 2048",
            0,"Saved context: ${saved ?: "N/A"} (0 = Auto)\nConfigured context: ${active ?: "N/A"}\nRuntime: ${runtime ?: "N/A"}\nThis checks the app configuration, not native capacity or maximum usable prompt length.")
    }
    fun counts(results:List<Result>)=listOf("PASS","FAIL","REVIEW","SKIP","CANCELLED").joinToString(" | "){s->"$s: ${results.count{it.status==s}}"}
    fun report(build:String,utc:String,model:String,compute:String,context:Int?,installed:Set<String>,results:List<Result>,elapsed:Long,stopped:Boolean,expectedCount:Int=cases.size+2,mode:String="Full")=buildString {
        append("GenieX Medical - automated regression report\nBuild: $build\nSuite: $suiteVersion ($mode)\nCompleted (UTC): $utc\nModel: $model\nRequested compute: $compute\nConfigured context: ${context ?: "N/A"}\nInstalled libraries: ${installed.sorted().joinToString()}\nRun status: ${if(stopped) "STOPPED (partial report)" else "Finished"}\nRecorded checks: ${results.size}/$expectedCount\nTotal elapsed: $elapsed ms\n${counts(results)}\n")
        append("Checks are structural regression markers, not clinical validation. Exact IDs/counts refer to the development library; updated databases may differ. No expected answers are sent to the production question pipeline. Timings are wall-clock, not measured backend utilization. Review proprietary source excerpts before sharing.\n")
        for(r in results) append("\n--------------------\n${r.id} | ${r.status} | ${r.elapsedMs} ms\nQuestion: ${r.question}\nAssessment: ${r.reason}\n\n${r.transcript}\n")
    }
}
