package com.geniex.demo.medical

import java.util.Base64
import kotlin.math.sqrt

/** Local discovery helpers: latent-semantic vectors are ranking hints, not medical evidence. */
object MedicalKnowledge {
    private val stop=setOf("what","which","when","where","about","with","from","does","drug","drugs","medical","tell","please","can","you","the","and","for","are","how","this","that","these","explain","why","information","research","evidence","search","find","is","of","a","an","in","to","on","it","be","as","might","would","could","should","receiving","given","also","more","mean","happen","happens","effect","effects")
    fun terms(question:String)=MedicalEvidence.norm(question).split(' ').filter{it.length>=2 && it !in stop}.distinct().take(10)
    fun ftsQuery(words:List<String>,all:Boolean=true)=words.filter{it.matches(Regex("[\\p{L}\\p{N}]+"))}.joinToString(if(all) " AND " else " OR "){"\"$it\""}
    fun vector(encoded:String,dimensions:Int):ByteArray?=runCatching{Base64.getDecoder().decode(encoded).takeIf{it.size==dimensions}}.getOrNull()
    fun queryVector(terms:List<ByteArray>,dimensions:Int):DoubleArray? {
        if(dimensions !in 2..96 || terms.isEmpty() || terms.any{it.size!=dimensions})return null
        val sum=DoubleArray(dimensions);for(row in terms)for(i in sum.indices)sum[i]+=row[i].toDouble()
        val n=sqrt(sum.sumOf{it*it});if(n==0.0)return null
        return DoubleArray(dimensions){sum[it]/n}
    }
    fun similarity(query:DoubleArray,row:ByteArray):Double {
        if(row.size!=query.size)return -1.0
        var dot=0.0;var n=0.0;for(i in row.indices){val v=row[i].toDouble();dot+=query[i]*v;n+=v*v}
        return if(n==0.0)-1.0 else dot/sqrt(n)
    }
    fun clinicalToxicology(label:String):Int {
        if(MedicalConversation.metadata(label))return 0
        val l=MedicalEvidence.norm(label.substringAfterLast('/'))
        return when {
            l.contains("mechanism of toxicity") -> 160
            l.contains("clinical presentation") -> 150
            l.contains("diagnosis") -> 140
            l.contains("treatment antidote") -> 130
            l.contains("treatment stabilization") -> 125
            l.contains("patient disposition") -> 120
            l.contains("treatment") -> 110
            l.contains("background") -> 100
            l.contains("toxicology") -> 90
            else -> 0
        }
    }
}
