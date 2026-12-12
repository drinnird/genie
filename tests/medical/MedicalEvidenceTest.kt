package com.geniex.demo.medical
fun main() {
    check(MedicalEvidence.mentions("Cefepime hydrochloride and vancomycin hydrochloride", "cefepime hydrochloride"))
    check(!MedicalEvidence.mentions("cefepimes", "cefepime"))
    val a=mapOf("Cefepime concentration" to "20 mg/mL", "Vancomycin concentration" to "5 mg/mL", "Chemical stability" to "stable")
    val b=mapOf("Cefepime concentration" to "40 mg/mL", "Vancomycin concentration" to "5 mg/mL", "Chemical stability" to "Not assessed in this study.")
    val compare=MedicalEvidence.comparison(a,b)
    check(compare[0].contains("20 mg/mL → 40 mg/mL (different reported values)"))
    check(compare[1].contains("same reported value"))
    check(compare[2].contains("unknown / incompletely reported"))
    val excerpts=listOf(MedicalEvidence.Excerpt("A","Cefepime","20 mg/mL"),MedicalEvidence.Excerpt("B","Chemical stability","Not assessed."))
    check(MedicalEvidence.selection("2,1",excerpts)==excerpts.reversed())
    for (bad in listOf("3","1,1","1,2,3,4","1. chemical claims","20 mg/mL","1\n2","<think>1</think>","9999999999999999999999")) check(MedicalEvidence.selection(bad,excerpts).isEmpty())
    check(MedicalEvidence.selectionPrompt("test",excerpts,8192)?.second==excerpts)
    check(MedicalEvidence.selectionPrompt("test",excerpts,256)==null)
    val huge=MedicalEvidence.Excerpt("X","huge","x".repeat(18000))
    check(MedicalEvidence.selectionPrompt("test",listOf(huge)+excerpts,4096)?.second==excerpts)
    println("MedicalEvidence policy tests passed")
}
