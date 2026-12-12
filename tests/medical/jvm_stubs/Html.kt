package android.text
object Html { const val FROM_HTML_MODE_LEGACY=0; fun fromHtml(s:String,mode:Int):CharSequence=s.replace(Regex("<[^>]+>"),"") }
