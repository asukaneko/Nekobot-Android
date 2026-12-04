package app.lianxu.independent

/** Keep possible tag prefixes until the next delta determines whether they are visible. */
internal class StreamVisibleText {
    private var hidden=false
    private var pending=""
    fun append(delta:String):String {
        val text=pending+delta
        pending=""
        return buildString {
            var start=0
            while(start<text.length){
                val marker=if(hidden)"</think>" else "<think>"
                val match=text.indexOf(marker,start,ignoreCase=true)
                if(match>=0){
                    if(!hidden)append(text,start,match)
                    start=match+marker.length
                    hidden=!hidden
                }else{
                    var tail=minOf(marker.length-1,text.length-start)
                    while(tail>0 && !text.regionMatches(text.length-tail,marker,0,tail,ignoreCase=true))tail--
                    if(!hidden)append(text,start,text.length-tail)
                    pending=text.takeLast(tail)
                    break
                }
            }
        }
    }
    fun finish():String=if(hidden)"" else pending
}
