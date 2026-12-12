package com.geniex.demo.medical
import android.content.Context
import java.io.File
import kotlin.coroutines.*
fun main(args:Array<String>){
    val library=MedicalLibrary(Context(File(args[0])))
    fun assertThat(value:Boolean,message:String){check(value){message};println("PASS $message")}
    val iv=library.answer("Y-site compatibility of Vancomycin hydrochloride and Cefepime hydrochloride")
    assertThat(iv.summary?.contains("2 matching result records")==true,"IV batch lookup")
    assertThat(iv.text.contains("40 mg/mL") && iv.text.contains("Not assessed in this study"),"IV original facts")
    val state=MedicalConversation.State(iv.topic!!,"test",iv.excerpts)
    val ross=library.answer("Why did the Ross study find incompatibility?",state)
    assertThat(ross.title.contains("7346233") && ross.summary?.contains("excessive subvisible particles")==true,"Ross follow-up")
    assertThat(ross.summary?.contains("Not assessed in this study")==true,"Ross chemical stability preserved")
    val compare=library.answer("compare IV records 6286821 7346233")
    assertThat(compare.text.contains("20 mg/mL → 40 mg/mL") && compare.text.contains("Chemically stable. → Not assessed in this study."),"Comparison numerical and chemical fidelity")
    val drug=library.answer("What is the mechanism of action of metoprolol?")
    assertThat(drug.summary?.contains("Synthetic mechanism")==true,"Monograph ranking")
    val follow=library.answer("What should I monitor for this medication?",MedicalConversation.State(drug.topic!!,"test",drug.excerpts))
    assertThat(follow.summary?.contains("Synthetic monitoring")==true,"Medication monitoring follow-up")
    val tox=library.answer("Acetaminophen overdose toxicity")
    assertThat(tox.text.contains("Synthetic substantive toxicology") && !tox.text.contains("Synthetic routine dosing"),"Toxicology exact link routing")
    val missing=library.answer("Unlinked Test Drug overdose")
    assertThat(missing.text.contains("Unresolved toxicology cross-reference") && missing.text.contains("Poison Control"),"Unresolved toxicology safe fallback")
    val topic=library.answer("Explain heart failure")
    assertThat(topic.summary?.contains("Synthetic heart failure overview")==true,"Phrase relevance ranking")
    val disease=library.answer("Heart failure in adults")
    assertThat(disease.summary?.contains("Synthetic heart failure overview")==true && disease.excerpts.none{MedicalConversation.metadata(it.heading)},"Substantive disease evidence")
    assertThat(library.answer("creatinine clearance").title=="Calculator references","Implicit calculator intent")
    assertThat(library.answer("CrCl").title=="Calculator references","Calculator alias")
    val plan=library.answer("Explain metoprolol and heart failure in adults")
    assertThat(plan.tools.size==2,"Exact multi-topic tool candidates")
    assertThat(MedicalAgent.toolSelection("{\"lookup\":[1,2]}",plan.tools)==plan.tools,"Valid tool plan")
    assertThat(MedicalAgent.toolSelection("{\"lookup\":[3]}",plan.tools).isEmpty(),"Reject unlisted tool")
    assertThat(MedicalAgent.toolSelection("{\"lookup\":[1,1]}",plan.tools).isEmpty(),"Reject duplicate tool")
    assertThat(MedicalEvidence.comparison(mapOf("x" to "1.2 mg"),mapOf("x" to "1-2 mg")).single().contains("different"),"Punctuation-sensitive numeric comparison")
    assertThat(library.discover("heart failure").any{it=="Heart failure in adults"},"FTS discovery")
    assertThat(library.indexedEvidence("Explain heart failure",null).any{it.id=="Section:8"},"Indexed evidence reloaded from authoritative library")
    assertThat(library.related("Acetaminophen").contains("Synthetic toxicology document"),"Exact link graph discovery")
    assertThat(MedicalKnowledge.clinicalToxicology("References: Toxicology")==0,"Bibliography excluded")
    assertThat(MedicalKnowledge.clinicalToxicology("Mechanism of Toxicity")>0,"Toxicology clinical sections ranked")
    val packet=MedicalSynthesis.packet("Explain metoprolol",null,drug.excerpts,8192)!!
    assertThat(MedicalSynthesis.check("The source describes a synthetic mechanism. [E1]",packet).text?.contains("Section:2")==true,"Cited synthesis")
    assertThat(MedicalSynthesis.check("The source gives 50 mg. [E1]",packet).text==null,"Reject unsafe numeric prose")
    assertThat(MedicalSynthesis.check("Uncited statement.",packet).text==null && MedicalSynthesis.check("Invalid source claim. [E9]",packet).text==null,"Reject unknown and missing citations")
    assertThat(!MedicalSynthesis.eligible("Acetaminophen overdose toxicity",tox),"High-risk synthesis blocked")
    val rephrase=library.answer("Explain that more simply",MedicalConversation.State(drug.topic!!,"test",drug.excerpts))
    assertThat(rephrase.topic=="Metoprolol" && rephrase.excerpts.any{it.id=="Section:2"},"Rephrasing retains source context")
    val qv=MedicalKnowledge.queryVector(listOf(byteArrayOf(127,0)),2)!!
    assertThat(MedicalKnowledge.similarity(qv,byteArrayOf(127,0))>0.99 && MedicalKnowledge.similarity(qv,byteArrayOf(0,127))<0.01,"Latent similarity")
    val riskyRephrase=library.answer("Explain that more simply",MedicalConversation.State("Acetaminophen","Acetaminophen overdose toxicity",tox.excerpts))
    assertThat(!MedicalSynthesis.eligible("Explain that more simply",riskyRephrase),"Rephrasing cannot bypass high-risk context")
    val ledger=MedicalIntelligence.merge(drug.excerpts,disease.excerpts)
    val request=MedicalIntelligence.request("Explain metoprolol and heart failure in adults",null,plan,ledger,8192,0,emptySet(),emptyList())!!
    assertThat(request.packet.sources.any{it.id=="Section:2"} && request.packet.sources.any{it.id=="Section:8"},"Agent multi-topic packet includes both sources")
    assertThat(request.thinking,"Adaptive thinking on complex request")
    val search=MedicalIntelligence.parse("LOOKUP SEARCH metoprolol mechanism\nLOOKUP TOPIC Heart failure in adults",true,4,emptySet())
    assertThat(search is MedicalIntelligence.Decision.Search && search.lookups.size==2,"Two validated local searches")
    assertThat(MedicalIntelligence.parse("LOOKUP SQL SELECT * FROM library_document",true,4,emptySet()) is MedicalIntelligence.Decision.Invalid,"Reject arbitrary tool")
    assertThat(MedicalIntelligence.parse("LOOKUP SEARCH metoprolol mechanism",true,4,setOf("SEARCH:metoprolol mechanism")) is MedicalIntelligence.Decision.Invalid,"Reject repeated tool")
    assertThat(MedicalIntelligence.parse("LOOKUP SEARCH metoprolol mechanism",false,4,emptySet()) is MedicalIntelligence.Decision.Invalid,"Enforce round budget")
    assertThat(MedicalIntelligence.parse("LOOKUP SEARCH metoprolol overdose",true,4,emptySet()) is MedicalIntelligence.Decision.Invalid,"Block high-risk tool query")
    assertThat(MedicalIntelligence.parse("LOOKUP SEARCH ../medical.db",true,4,emptySet()) is MedicalIntelligence.Decision.Invalid,"Reject path access")
    assertThat(MedicalIntelligence.finalText("<think>draft</think>Final. [E1]")=="Final. [E1]" && MedicalIntelligence.finalText("<think>unfinished").isEmpty(),"Thinking block handling")
    val fetched=library.agentLookup(MedicalIntelligence.Lookup("SEARCH","metoprolol mechanism"),emptyList())
    assertThat(fetched.excerpts.any{it.id=="Section:2"},"Agent searches actual library")
    assertThat(library.agentLookup(MedicalIntelligence.Lookup("SECTION","2"),emptyList()).excerpts.isEmpty(),"Reject unoffered section")
    assertThat(library.agentLookup(MedicalIntelligence.Lookup("SECTION","2"),drug.excerpts).excerpts.any{it.id=="Section:2"},"Read offered section")
    assertThat(!MedicalIntelligence.eligible("Explain that more simply",riskyRephrase,MedicalConversation.State("Acetaminophen","Acetaminophen overdose toxicity",tox.excerpts)),"Agent protects risky follow-up")
    assertThat(MedicalIntelligence.educational("Tell me more") && MedicalIntelligence.educational("Why do warfarin and amiodarone interact") && !MedicalIntelligence.educational("How much should I give my patient"),"Educational intent vs clinical instruction")
    assertThat(MedicalIntelligence.request("Explain that",null,plan,emptyList(),8192,MedicalIntelligence.MAX_ROUNDS-1,emptySet(),emptyList())==null,"No answer without evidence on final round")
    fun <T> runImmediate(block:suspend ()->T):T {
        var result:Result<T>?=null
        block.startCoroutine(object:Continuation<T>{override val context=EmptyCoroutineContext;override fun resumeWith(r:Result<T>){result=r}})
        return result!!.getOrThrow()
    }
    var calls=0;var fetches=0
    val outcome=runImmediate { MedicalIntelligence.run("Explain metoprolol and heart failure in adults",null,plan,drug.excerpts,8192,{false}, { req,round ->
        calls++
        when(round){
            0 -> "LOOKUP TOPIC Heart failure in adults"
            1 -> {check(req.packet.sources.any{it.id=="Section:8"}); "LOOKUP SEARCH metoprolol monitoring"}
            else -> {check(req.packet.sources.any{it.id=="Section:3"});val m=req.packet.sources.indexOfFirst{it.id=="Section:2"}+1;val h=req.packet.sources.indexOfFirst{it.id=="Section:8"}+1;"The synthetic mechanism and synthetic heart failure overview are separate references. [E$m] [E$h]"}
        }
    },{ lookup,offered -> fetches++;library.agentLookup(lookup,offered) }) }
    assertThat(calls==3 && fetches==2 && outcome.accepted?.contains("Section:8")==true && outcome.records.any{it.id=="Section:3"},"Production agent loop: two retrieval rounds then cited answer")
    val repaired=runImmediate { MedicalIntelligence.run("Explain metoprolol",null,drug,drug.excerpts,8192,{false},{req,round->if(round==0)"No citation" else {check(!req.thinking);"The synthetic mechanism is described in this reference. [E1]"}},{_,_->error("Unexpected fetch")}) }
    assertThat(repaired.accepted!=null && repaired.trace.any{it.contains("rejected")},"Bounded answer repair")
    val stopped=runImmediate { MedicalIntelligence.run("Explain metoprolol",null,drug,drug.excerpts,8192,{true},{_,_->error("Unexpected generation")},{_,_->error("Unexpected fetch")}) }
    assertThat(stopped.accepted==null,"Cancelled agent does not generate or retrieve")
    assertThat(MedicalSynthesis.check("Quantum entanglement creates blue unicorns. [E1]",packet,true).text==null,"Reject disconnected cited prose")
    val chemical=MedicalIntelligence.merge(emptyList(),ross.excerpts)
    assertThat(chemical.any{it.heading=="Chemical stability" && it.body=="Not assessed in this study."},"Preserve short missing-data statements")
    assertThat(MedicalIntelligence.eligible("Why did the Ross study find incompatibility?",ross,state),"Research interpretation can use resolved IV source")
    assertThat(library.agentLookup(MedicalIntelligence.Lookup("IV_RECORD","7346233"),emptyList()).excerpts.isEmpty(),"Reject unoffered IV study")
    assertThat(library.agentLookup(MedicalIntelligence.Lookup("IV_RECORD","7346233"),ross.excerpts).excerpts.any{it.id=="IV:7346233"},"Read offered IV study")
    assertThat(!MedicalIntelligence.eligible("Was chemical stability assessed in that study?",ross,state),"Exact study lookup avoids inference")
    assertThat(MedicalIntelligence.educational("What should I monitor for this medication?") && !MedicalIntelligence.educational("How much should I give my patient"),"General monitoring vs patient-specific decisions")
    assertThat(MedicalReview.expand("Explain HFrEF").contains("reduced ejection fraction"),"Abbreviation expansion for retrieval")
    assertThat(MedicalReview.facets("Explain the mechanism and why it matters").size==2,"Multi-facet query decomposition")
    val reviewPacket=MedicalSynthesis.Packet("test",listOf(MedicalEvidence.Excerpt("Section:99","Mechanism","The synthetic medicine decreases receptor activity. This effect is not established in children.","Synthetic monograph")),256)
    val draft="The synthetic medicine decreases receptor activity. [E1]"
    val good="C1 SUPPORTED E1 | decreases receptor activity\nCONFIDENCE MEDIUM\nCOVERAGE COMPLETE"
    assertThat(MedicalReview.assess(draft,reviewPacket,good).let{it.accepted && it.coverage==100 && it.modelConfidence=="MEDIUM"},"Claim review valid citation and verbatim quote")
    assertThat(!MedicalReview.assess(draft,reviewPacket,"C1 SUPPORTED E1 | increases receptor activity").accepted,"Reject fabricated evidence quote")
    assertThat(!MedicalReview.assess(draft,reviewPacket,"C1 CONTRADICTED").accepted,"Contradiction blocks draft")
    assertThat(!MedicalReview.assess(draft,reviewPacket,"C1 SUPPORTED E2 | decreases receptor activity").accepted,"Reject wrong-source review")
    assertThat(!MedicalReview.assess(draft,reviewPacket,good+"\nC1 SUPPORTED E1 | decreases receptor activity").accepted,"Reject duplicate claim verdict")
    assertThat(!MedicalReview.assess("The medicine decreases receptor activity. It is established in children. [E1]",reviewPacket,good).accepted,"Require review of every sentence")
    assertThat(MedicalReview.assess(draft,reviewPacket,"C1 UNCERTAIN").coverage==0,"Flag uncertain draft without false pass")
    assertThat(MedicalReview.request("Explain",draft,reviewPacket,8192)?.reviewing==true,"Dedicated review prompt")
    val longBody=("Unrelated material. ".repeat(40))+"Receptor activity is reduced in adults. This was not assessed in children. "+("Other material. ".repeat(40))
    assertThat(MedicalReview.passage(longBody,"receptor activity",220)?.contains("not assessed in children")==true,"Relevant passage keeps adjacent qualifier")
    val reviewReply=MedicalEvidence.Reply("Medical reference","source",reviewPacket.sources,topic="Synthetic medicine")
    var reviewCalls=0
    val reviewed=runImmediate { MedicalIntelligence.run("Explain synthetic medicine",null,reviewReply,reviewPacket.sources,8192,{false},{req,_->if(req.reviewing){reviewCalls++;good}else draft},{_,_->error("Unexpected fetch")},verify=true) }
    assertThat(reviewed.accepted!=null && reviewed.assessment?.accepted==true && reviewCalls==1,"Production review loop accepts supported draft")
    var correctionCalls=0
    val corrected=runImmediate { MedicalIntelligence.run("Explain synthetic medicine",null,reviewReply,reviewPacket.sources,8192,{false},{req,_->if(req.reviewing){correctionCalls++;if(correctionCalls==1)"C1 CONTRADICTED" else good}else draft},{_,_->error("Unexpected fetch")},verify=true) }
    assertThat(corrected.accepted!=null && correctionCalls==2 && corrected.trace.any{it.contains("Claim review")},"Bounded review repair path")
    val rejected=runImmediate { MedicalIntelligence.run("Explain synthetic medicine",null,reviewReply,reviewPacket.sources,8192,{false},{req,_->if(req.reviewing)"C1 UNSUPPORTED" else draft},{_,_->error("Unexpected fetch")},verify=true) }
    assertThat(rejected.accepted==null && rejected.assessment?.coverage==0,"Persistently unsupported draft falls back")
    assertThat(MedicalRegression.selected(true).size<MedicalRegression.cases.size && MedicalRegression.selected(false)==MedicalRegression.cases,"Quick and full device suite selection")
    val ivReview=MedicalSynthesis.Packet("test",listOf(MedicalEvidence.Excerpt("IV:99","Chemical stability","Not assessed in this study.")),256)
    assertThat(MedicalReview.assess("Chemical stability was assessed. [E1]",ivReview,"C1 SUPPORTED E1 | assessed in this study").let{!it.accepted && it.findings.single().verdict=="CONTRADICTED"},"Deterministic missing-data contradiction overrides self-review")
    assertThat(MedicalReview.sourceKind(MedicalEvidence.Excerpt("Section:1","Monitoring","test","Test — Pediatric and Neonatal Lexi-Drugs")).contains("Pediatric"),"Population-aware source labeling")
    assertThat(MedicalConversation.isRephrase("What is the cellular mechanism?"),"Cellular-depth follow-up recognized")
    println("Alpha 4 repository tests passed")

}
