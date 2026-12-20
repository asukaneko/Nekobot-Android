package app.lianxu.independent

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import java.text.BreakIterator
import java.util.Locale

internal fun normalizeChatField(value:TextFieldValue,maxChars:Int=ChatComposerRules.MAX_CHARS):TextFieldValue {
    val text=value.text.take(maxChars)
    if(text.isEmpty())return value.copy(text="",selection=TextRange(0),composition=null)
    fun span(range:TextRange):TextRange {
        val a=range.min.coerceIn(0,text.length);val b=range.max.coerceIn(0,text.length)
        return if(a<=b)TextRange(a,b) else TextRange(b,a)
    }
    return value.copy(text=text,selection=span(value.selection),composition=value.composition?.let(::span))
}

internal fun chatFieldValue(text:String,selection:TextRange,composition:TextRange?=null):TextFieldValue =
    normalizeChatField(TextFieldValue(text,selection=selection,composition=composition),ChatComposerRules.MAX_CHARS)

/** Finalize an IME composing region before a tray edit so a stale composition never glues onto the new text. */
internal fun closeChatComposition(value:TextFieldValue):TextFieldValue {
    val comp=value.composition?:return value
    val text=value.text
    val cs=comp.min.coerceIn(0,text.length);val ce=comp.max.coerceIn(0,text.length)
    val sel=value.selection
    val selection=if(sel.min<=ce&&sel.max>=cs)TextRange(ce) else TextRange(sel.min.coerceIn(0,text.length),sel.max.coerceIn(0,text.length))
    return value.copy(selection=selection,composition=null)
}

/** Insert one whole emoji at the current selection; reject it entirely if it cannot fit under MAX_CHARS. */
internal fun insertChatEmoji(value:TextFieldValue,emoji:String,maxChars:Int=ChatComposerRules.MAX_CHARS):TextFieldValue {
    val base=closeChatComposition(normalizeChatField(value,maxChars))
    val text=base.text
    val start=base.selection.min.coerceIn(0,text.length)
    val end=base.selection.max.coerceIn(0,text.length)
    val next=text.substring(0,start)+emoji+text.substring(end)
    if(next.length>maxChars)return value
    return base.copy(text=next,selection=TextRange(start+emoji.length),composition=null)
}

/** Delete one complete grapheme cluster before the caret (or the selected range), never half a ZWJ/skin-tone emoji. */
internal fun backspaceChatCluster(value:TextFieldValue):TextFieldValue {
    val base=closeChatComposition(normalizeChatField(value))
    val text=base.text
    val start=base.selection.min.coerceIn(0,text.length)
    val end=base.selection.max.coerceIn(0,text.length)
    if(start!=end){
        val next=text.removeRange(start,end)
        return base.copy(text=next,selection=TextRange(start),composition=null)
    }
    if(start==0)return base.copy(selection=TextRange(0),composition=null)
    val iterator=BreakIterator.getCharacterInstance(Locale.ROOT)
    iterator.setText(text)
    val previous=iterator.preceding(start)
    val cut=if(previous==BreakIterator.DONE)0 else previous.coerceIn(0,start)
    if(cut>=start)return base.copy(selection=TextRange(start),composition=null)
    val next=text.removeRange(cut,start)
    return base.copy(text=next,selection=TextRange(cut),composition=null)
}
