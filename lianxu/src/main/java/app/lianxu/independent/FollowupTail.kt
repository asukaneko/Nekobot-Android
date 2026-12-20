package app.lianxu.independent

import com.google.gson.JsonElement
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger

/** Only an unquoted protocol tag outside a Markdown fence is reserved: a standalone line or an inline trailing tag. */
internal class FollowupTail {
    companion object {
        private const val STEM="[[lx-followup"
        private const val PREFIX=STEM+":"
        const val TOOL_PARAM_NAME="followup_minutes"
        val TOOL_PARAM:Map<String,Any> = mapOf(
            "type" to "integer",
            "minimum" to 0,
            "maximum" to 180,
            "description" to "开启短时追问时可一并填写：需稍后再找对方填 5 至 180，无需追问填 0；未填时沿用正文末行 [[lx-followup:N]]"
        )
        const val INSTRUCTION="每轮回复结束时，完全按你当下的情绪、性格和两人语境，自己决定待会儿想不想主动再找对方：如果想过会儿惦记一下、接着聊或来哄对方，按你觉得自然的时机填 5 至 180 分钟（若对方提前发消息会自动取消，不必担心打扰）；如果此刻想给彼此空间、正在赌气、该让对方安心睡觉或觉得没必要追问，就填 0。纯文字回复在末行单独写 [[lx-followup:N]]；这一轮调用了带 followup_minutes 字段的工具，就把分钟填在那个字段里，末行不必再写标记。标记会自动剥离，用户不可见。"
        private val INTEGER_TEXT=Regex("^[+-]?[0-9]+$")
        private fun parseIntegerString(raw:String):Int? {
            val trimmed=raw.trim()
            if(!INTEGER_TEXT.matches(trimmed))return null
            return trimmed.toIntOrNull()?.takeIf{it in 5..180} ?: 0
        }
        private fun parseNumericToken(text:String):Int? {
            val trimmed=text.trim()
            if(INTEGER_TEXT.matches(trimmed))return trimmed.toIntOrNull()?.takeIf{it in 5..180} ?: 0
            return runCatching {
                val raw=trimmed.toBigDecimal()
                if(raw.compareTo(BigDecimal.ZERO)==0)return 0
                val decimal=raw.stripTrailingZeros()
                if(decimal.scale()>0)return null
                if(decimal.signum()<0 || decimal.precision().toLong()-decimal.scale().toLong()>3L)return 0
                decimal.toInt().takeIf{it in 5..180} ?: 0
            }.getOrNull()
        }
        /** Parses an optional tool-level followup_minutes value without failing the parent tool call. */
        fun parseToolMinutes(value:Any?):Int? = when(value) {
            null, JSONObject.NULL -> null
            is JsonElement -> when {
                value.isJsonNull || !value.isJsonPrimitive -> null
                value.asJsonPrimitive.isNumber -> parseNumericToken(value.asJsonPrimitive.asString)
                value.asJsonPrimitive.isString -> parseIntegerString(value.asJsonPrimitive.asString)
                else -> null
            }
            is Int -> if(value in 5..180) value else 0
            is Long -> if(value in 5L..180L) value.toInt() else 0
            is Short -> if(value.toInt() in 5..180) value.toInt() else 0
            is Byte -> if(value.toInt() in 5..180) value.toInt() else 0
            is BigInteger -> parseNumericToken(value.toString())
            is Double -> if(value.isFinite()) parseNumericToken(BigDecimal.valueOf(value).toString()) else null
            is Float -> if(value.isFinite()) parseNumericToken(BigDecimal.valueOf(value.toDouble()).toString()) else null
            is BigDecimal -> parseNumericToken(value.toString())
            is String -> parseIntegerString(value)
            else -> null
        }
        fun parse(text:String):Pair<String,Int> = read(text).let { (body, minutes) -> body to (minutes ?: 0) }

        /** Null keeps an omitted instruction distinct from a terminal instruction to schedule nothing. */
        fun read(text:String):Pair<String,Int?> {
            val tail=FollowupTail()
            val body=tail.append(text)+tail.finish()
            return body to tail.decision.takeIf { body.isNotBlank() }
        }
    }
    // Legacy standalone line-start protocol state.
    private val prefix=StringBuilder()
    private var separator=""
    private var ordinary=false
    private var control=false
    private var closeAt=0
    private var seen=false
    private var fence:Char?=null
    private var start=true
    private var fenceRun=0
    private var fenceChar=' '
    private var fenceWidth=0
    private var fenceInfo=false
    private var cr=false
    private var decision:Int?=null
    val minutes get()=decision ?: 0

    // Inline trailing protocol state: only staged and consumed by finish().
    private val pendingWs=StringBuilder()
    private val candidate=StringBuilder()
    private var inlineState=0 // 0 none, 1 matching PREFIX, 2 digits, 3 first ']', 4 trailing whitespace
    private var inlineMatched=0
    private var inlineDigits=0
    private val inlineNumber=StringBuilder()

    private fun outFenced()=fence!=null
    private fun isInlineTrailingWhitespace(c:Char)=c==' '||c=='\t'||c=='\r'||c=='\n'
    private fun resetInline(){
        candidate.clear();inlineState=0;inlineMatched=0;inlineDigits=0;inlineNumber.clear()
    }
    private fun failInline(out:StringBuilder){
        out.append(candidate);resetInline()
    }
    private fun flushInline(out:StringBuilder){
        if(inlineState>0)failInline(out)
        if(pendingWs.isNotEmpty()){out.append(pendingWs);pendingWs.clear()}
    }
    private fun emitInlineChar(out:StringBuilder,c:Char){
        while(true){
            when(inlineState){
                1->{
                    if(c==PREFIX[inlineMatched]){
                        candidate.append(c);inlineMatched++
                        if(inlineMatched==PREFIX.length)inlineState=2
                    }else{failInline(out);continue}
                }
                2->when{
                    c in '0'..'9'&&inlineDigits<3->{candidate.append(c);inlineDigits++;inlineNumber.append(c)}
                    c==']'&&inlineDigits in 1..3->{candidate.append(c);inlineState=3}
                    else->{failInline(out);continue}
                }
                3->{
                    if(c==']'){candidate.append(c);inlineState=4}
                    else{failInline(out);continue}
                }
                4->{
                    if(isInlineTrailingWhitespace(c))candidate.append(c)
                    else{
                        out.append(candidate);resetInline();continue
                    }
                }
                else->{
                    if(c==' '||c=='\t')pendingWs.append(c)
                    else if(c=='['){
                        candidate.append(pendingWs);pendingWs.clear();candidate.append(c)
                        inlineState=1;inlineMatched=1
                    }else{
                        if(pendingWs.isNotEmpty()){out.append(pendingWs);pendingWs.clear()}
                        out.append(c)
                    }
                }
            }
            break
        }
    }
    private fun emitText(out:StringBuilder,text:CharSequence,fenced:Boolean){
        if(text.isEmpty())return
        if(fenced){
            flushInline(out)
            out.append(text)
        }else for(c in text)emitInlineChar(out,c)
    }
    private fun emitRaw(out:StringBuilder,text:CharSequence){
        if(text.isNotEmpty())emitText(out,text,outFenced())
    }
    private fun emitRawChar(out:StringBuilder,c:Char){
        if(outFenced()){
            flushInline(out);out.append(c)
        }else emitInlineChar(out,c)
    }
    private fun finishInline(out:StringBuilder){
        when(inlineState){
            4->{
                val parsed=inlineNumber.toString().toIntOrNull()?.takeIf{it in 5..180}?:0
                decision=parsed
                resetInline()
            }
            1,2,3->failInline(out)
            else->if(pendingWs.isNotEmpty()){out.append(pendingWs);pendingWs.clear()}
        }
    }
    private fun newline(out:StringBuilder,sep:String){
        if(control){
            flushInline(out)
            val tag=prefix.toString().trimEnd()
            val n=tag.removePrefix(PREFIX).removeSuffix("]]").trim()
            decision=if(!seen && tag.startsWith(PREFIX) && tag.endsWith("]]") && n.length in 1..3 && n.all(Char::isDigit))n.toInt().takeIf{it in 5..180}?:0 else 0
            seen=true
        }else{
            if(!ordinary){
                emitRaw(out,separator)
                emitRaw(out,prefix)
                if(prefix.isEmpty() && separator.isNotEmpty()){emitRaw(out,sep);separator=""}else separator=sep
            }else separator=sep
        }
        if(fenceRun>=3 && (fence==null || fenceChar==fence && fenceRun>=fenceWidth && !fenceInfo)){
            if(fence==null){fence=fenceChar;fenceWidth=fenceRun}else{fence=null}
        }
        prefix.clear();closeAt=0;control=false;ordinary=false;start=true;fenceRun=0;fenceInfo=false
    }
    fun append(chunk:String):String {
        val out=StringBuilder()
        for(c in chunk){
            if(cr){cr=false;newline(out,if(c=='\n')"\r\n" else "\r");if(c=='\n')continue}
            if(c=='\r'){cr=true;continue}
            if(c=='\n'){newline(out,"\n");continue}
            if(start){
                if(c==' ' && fenceRun==0)Unit
                else if((c=='`'||c=='~') && (fenceRun==0 || c==fenceChar)){fenceChar=c;fenceRun++}
                else start=false
            }
            if(!start && fenceRun>=3 && !c.isWhitespace())fenceInfo=true
            if(control){
                prefix.append(c)
                if(closeAt==0 && c==']' && prefix[prefix.length-2]==']')closeAt=prefix.length
                else if(closeAt>0 && !c.isWhitespace()){
                    emitRaw(out,separator)
                    emitRaw(out,prefix.substring(closeAt))
                    prefix.clear();separator="";control=false;ordinary=true;seen=true;decision=null
                }
                continue
            }
            if(ordinary){emitRawChar(out,c);continue}
            prefix.append(c)
            if(fence==null && STEM.startsWith(prefix)){
                if(prefix.length==STEM.length)control=true
            }else{
                decision=null
                emitRaw(out,separator)
                emitRaw(out,prefix)
                separator="";prefix.clear();ordinary=true
            }
        }
        return out.toString()
    }
    fun finish():String {
        val out=StringBuilder()
        if(cr){cr=false;newline(out,"\r")}
        if(control){newline(out,"");separator=""}
        else if(!ordinary){
            if(!(seen && prefix.isEmpty()) && (prefix.length<3 || !STEM.startsWith(prefix))){
                emitRaw(out,separator)
                emitRaw(out,prefix)
            }
            if(prefix.isNotEmpty())decision=null
        }
        finishInline(out)
        return out.toString()
    }
}
