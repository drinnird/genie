package com.geniex.demo.medical
fun main(){
    val c=MedicalRegression.cases.first()
    val a=c.expected.joinToString("\n")
    check(MedicalRegression.assess(c,a,"","native").first=="PASS")
    check(MedicalRegression.assess(c,"8 matching result records","", "native").first=="FAIL")
    val int=MedicalRegression.cases.first{it.id=="INT-01"}
    check(MedicalRegression.assess(int,int.expected.joinToString(" "),int.audit.joinToString(" "),"native").first=="PASS")
    check(MedicalRegression.assess(int,int.expected.joinToString(" ")+" 14066",int.audit.joinToString(" "),"native").first=="FAIL")
    val tox=MedicalRegression.cases.first{it.id=="TOX-01"}
    check(MedicalRegression.assess(tox,tox.expected.joinToString(" "),"","native").first=="REVIEW")
    val probe=MedicalRegression.probe(8192)!!
    check(MedicalEvidence.selection("2",probe.second).single().id=="SYNTHETIC:2")
    check(MedicalEvidence.selection("2,3",probe.second).size==2)
    val report=MedicalRegression.report("test","now","model","hybrid",8192,setOf("db"),listOf(MedicalRegression.Result("IV-01","question","PASS","marker",1,"μg/mL ≥")),3,true)
    check(report.contains("STOPPED") && report.contains("μg/mL ≥") && report.contains("PASS: 1"))
    check(MedicalRegression.cases.map{it.id}.distinct().size==MedicalRegression.cases.size)
    println("Medical regression suite tests passed")
}
