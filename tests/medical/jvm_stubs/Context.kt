package android.content
import android.net.Uri
import android.database.Cursor
import java.io.File
open class Context(val noBackupFilesDir:File) { val contentResolver=ContentResolver() }
class ContentResolver { fun query(uri:Uri,cols:Array<String>,a:String?,b:Array<String>?,c:String?):Cursor?=null; fun openInputStream(uri:Uri):java.io.InputStream?=null }
