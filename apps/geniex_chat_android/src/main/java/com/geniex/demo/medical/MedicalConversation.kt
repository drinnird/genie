package com.geniex.demo.medical

/** Small, per-chat state. Never store a clinical assertion produced by the model. */
object MedicalConversation {
    data class State(val topic: String, val question: String, val records: List<MedicalEvidence.Excerpt>, val educationalContext:Boolean=MedicalSynthesis.educational(question), val turns:List<MedicalIntelligence.Turn> = emptyList())
    private val follow = Regex("^(why|how|what|which|was|were|did|does|is|are|can|could|show|explain|compare|tell|and|what about)\\b")
    fun study(question: String, state: State?): String? {
        val q = MedicalEvidence.norm(question)
        if (state == null || !follow.containsMatchIn(q)) return null
        val citations = state.records.filter { it.id.startsWith("IV:") && it.heading == "Citations" }
        val matches = citations.filter { e ->
            val surname = MedicalEvidence.norm(e.body).substringBefore(' ')
            surname.length >= 3 && MedicalEvidence.mentions(q, surname) || MedicalEvidence.mentions(q,e.id.substringAfter(':'))
        }.map { it.id.substringAfter(':') }.distinct()
        return matches.singleOrNull()
    }
    fun isStudyFollowup(question: String): Boolean {
        val q=MedicalEvidence.norm(question)
        return follow.containsMatchIn(q) && Regex("\\b(study|studies|record|findings|particles|incompatibility|chemical stability|physical compatibility|methods|citations)\\b").containsMatchIn(q)
    }
    fun studyFocus(question: String): Set<String> {
        val q=MedicalEvidence.norm(question)
        return when {
            q.contains("chemical") || q.contains("stability") -> setOf("Chemical stability")
            q.contains("method") || q.contains("test") -> setOf("Methods")
            q.contains("citation") || q.contains("reference") -> setOf("Citations")
            q.contains("why") || q.contains("incompatib") || q.contains("particle") || q.contains("physical") -> setOf("Physical compatibility","Chemical stability","Notes")
            else -> emptySet()
        }
    }
    fun sectionIntent(question: String): String? {
        val q=MedicalEvidence.norm(question)
        return when {
            Regex("\\b(overdose|overdoses|poisoning|toxicity|toxicology|toxic)\\b").containsMatchIn(q) -> "tox"
            Regex("\\b(monitor|monitoring|nursing)\\b").containsMatchIn(q) -> "monitor"
            (Regex("\\b(mechanism|how does it work|how does that work)\\b").containsMatchIn(q) || Regex("^how does .+ work$").matches(q)) -> "mechanism"
            Regex("\\b(side effects|adverse|adverse effects)\\b").containsMatchIn(q) -> "adverse"
            Regex("\\b(contraindication|contraindications)\\b").containsMatchIn(q) -> "contraindication"
            Regex("\\b(warning|warnings|precautions)\\b").containsMatchIn(q) -> "warning"
            Regex("\\b(dose|doses|dosing|dosage)\\b").containsMatchIn(q) -> "dos"
            Regex("\\b(indication|indications|used for|uses|why is it used)\\b").containsMatchIn(q) -> "use"
            Regex("\\b(breastfeeding|lactation)\\b").containsMatchIn(q) -> "breastfeed"
            Regex("\\b(pregnancy|pregnant)\\b").containsMatchIn(q) -> "pregnan"
            Regex("\\b(administration|administer)\\b").containsMatchIn(q) -> "administration"
            else -> null
        }
    }
    fun calcTerm(question: String): String? {
        val q=MedicalEvidence.norm(question)
        if(q.startsWith("calculator ")) return q.removePrefix("calculator ")
        return when {
            q in setOf("crcl","creatinine clearance","calculate creatinine clearance") -> "creatinine clearance"
            q.contains("cockcroft gault") -> "cockcroft-gault"
            q in setOf("egfr","estimated gfr","estimate gfr","calculate egfr") || q.contains("ckd epi") -> "ckd-epi"
            else -> null
        }
    }
    fun isRephrase(question:String):Boolean = MedicalEvidence.norm(question) in setOf("explain that more simply","explain that","explain this","explain it","what does that mean","what does this mean","can you explain that","can you explain that more simply","why does that happen","explain the mechanism further","tell me more","go into more detail","what is the cellular mechanism","explain at the cellular level","explain it at the cellular level","at the cellular level")
    fun usePreviousMedication(question: String): Boolean {
        val q=MedicalEvidence.norm(question)
        return sectionIntent(q)!=null && (q in setOf("monitoring","side effects","adverse effects","contraindications","warnings","mechanism of action","dosing","toxicity","administration") || Regex("\\b(it|this drug|that medication|this medication)\\b").containsMatchIn(q) && !Regex("\\b(patient|my|me|he|she|child|baby|instead|switch)\\b").containsMatchIn(q))
    }
    fun topicScore(question: String, title: String, words: List<String>): Int = normalizedTopicScore(MedicalEvidence.norm(question), MedicalEvidence.norm(title), words)
    fun normalizedTopicScore(q:String,t:String,words:List<String>): Int {
        val tokens=t.split(' ').toSet(); val overlap=words.count { it in tokens }
        if(overlap==0) return 0
        val phrase=words.joinToString(" ")
        return overlap*10 + (if(words.size>1 && (" $t ").contains(" $phrase ")) 80 else 0) + (if(t==q || t==phrase) 100 else 0) - (tokens.size-overlap).coerceAtLeast(0)
    }
    fun metadata(label: String): Boolean {
        val leaf=MedicalEvidence.norm(label.substringAfterLast('/'))
        return leaf in setOf("name","pronunciation","index terms","consumer information use and disclaimer","images","references","pricing us","pricing canada","brand names us","brand names canada") || leaf.startsWith("consumer information") || leaf.startsWith("references ")
    }
}

/** Indexed name vocabulary: candidate lookup touches only first-token buckets. */
class MedicalNames(names: Collection<String>) {
    private val entries=names.distinct().map { it to MedicalEvidence.norm(it) }.filter { it.second.length>=3 }
    private val first=entries.groupBy { it.second.substringBefore(' ') }
    fun exact(question: String): List<String> {
        val q=" ${MedicalEvidence.norm(question)} "
        val matches=q.trim().split(' ').distinct().flatMap { first[it].orEmpty() }.filter { q.contains(" ${it.second} ") }.sortedByDescending { it.second.length }
        return matches.filter { a -> matches.none { b -> a.second!=b.second && " ${b.second} ".contains(" ${a.second} ") } }.map { it.first }.distinct().take(12)
    }
    fun ranked(question: String, words: List<String>, limit: Int=15): List<String> {
        val q=MedicalEvidence.norm(question)
        return entries.mapNotNull { (title,normalized) -> MedicalConversation.normalizedTopicScore(q,normalized,words).takeIf{it>0}?.let{title to it} }.sortedWith(compareByDescending<Pair<String,Int>> { it.second }.thenBy { it.first }).take(limit).map{it.first}
    }
}
