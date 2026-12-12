package android.database
class Cursor(val columnNames:Array<String>,private val rows:List<List<String?>>):AutoCloseable {
    private var pos=-1
    fun moveToNext():Boolean {pos++;return pos<rows.size}
    fun moveToFirst():Boolean {pos=0;return rows.isNotEmpty()}
    fun getString(i:Int):String?=rows[pos][i]
    fun isNull(i:Int)=rows[pos][i]==null
    fun getLong(i:Int)=rows[pos][i]!!.toLong()
    override fun close() {}
}
