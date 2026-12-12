package com.geniex.demo.medical

/** The model can select only locally enumerated tools. No arbitrary SQL, URLs or record IDs. */
object MedicalAgent {
    fun toolPrompt(question:String, options:List<String>,context:Int):String? {
        if(options.size !in 2..3 || context<1024) return null
        val prompt="Choose up to two independent medical reference lookups for the question. Output ONLY JSON {\"lookup\":[1,2]} (indices of offered tools). Never add facts.\nQuestion: ${question.take(700)}\n" + options.mapIndexed{i,t->"${i+1}. search_medical: $t"}.joinToString("\n")
        return prompt.takeIf{it.length<(context-512)*2}
    }
    fun toolSelection(raw:String?, options:List<String>):List<String> {
        val m=Regex("""\{\s*"lookup"\s*:\s*\[\s*([1-9][0-9]*(?:\s*,\s*[1-9][0-9]*)?)\s*]\s*}""").matchEntire(raw?.trim().orEmpty()) ?: return emptyList()
        val ids=m.groupValues[1].split(',').map{it.trim().toIntOrNull() ?: return emptyList()}
        if(ids.any{it !in 1..options.size} || ids.distinct().size!=ids.size) return emptyList()
        return ids.map{options[it-1]}
    }
    fun combine(replies:List<MedicalEvidence.Reply>):MedicalEvidence.Reply {
        val text=replies.joinToString("\n\n---\n\n"){"## ${it.title}\n${it.text}"}
        val summary="Related local references (independent findings; no causal or treatment relationship established):\n\n"+replies.joinToString("\n\n"){"**${it.topic ?: it.title}**\n${it.summary ?: it.text}"}
        return MedicalEvidence.Reply("Related medical evidence",text,replies.flatMap{it.excerpts},summary=summary,topic=replies.mapNotNull{it.topic}.distinct().joinToString(" + ").takeIf{it.isNotBlank()},direct=true,actions=replies.flatMap{it.actions}.distinct().take(5))
    }
}
