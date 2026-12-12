package android.database.sqlite
import android.database.Cursor
import java.util.Base64
class SQLiteDatabase(private val path:String):AutoCloseable {
    companion object {
        const val OPEN_READONLY=1; const val NO_LOCALIZED_COLLATORS=16
        fun openDatabase(path:String,ignored:Any?,flags:Int)=SQLiteDatabase(path)
        private val bridge by lazy { ProcessBuilder("python3","-u",System.getenv("MED_SQL_BRIDGE") ?: error("MED_SQL_BRIDGE missing")).redirectError(ProcessBuilder.Redirect.INHERIT).start() }
        private val writer by lazy {bridge.outputStream.bufferedWriter()}
        private val reader by lazy {bridge.inputStream.bufferedReader()}
        private fun enc(s:String)="+"+Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))
        private fun dec(s:String):String?=if(s=="-")null else String(Base64.getDecoder().decode(s.removePrefix("+")),Charsets.UTF_8)
        @Synchronized private fun query(path:String,sql:String,args:Array<out String>?):Cursor {
            writer.write((listOf(path,sql)+args.orEmpty()).joinToString("\t",transform=::enc));writer.newLine();writer.flush()
            val header=reader.readLine() ?: error("SQL bridge closed")
            check(!header.startsWith("ERROR")){header}
            val cols=header.split('\t').map{dec(it)!!}.toTypedArray()
            val rows=mutableListOf<List<String?>>()
            while(true){val line=reader.readLine() ?: error("SQL bridge closed");if(line=="END")break;rows.add(line.split('\t').map(::dec))}
            return Cursor(cols,rows)
        }
    }
    fun rawQuery(sql:String,args:Array<out String>?):Cursor=query(path,sql,args)
    override fun close(){}
}
