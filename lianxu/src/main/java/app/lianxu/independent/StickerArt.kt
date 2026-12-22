@file:Suppress("DEPRECATION")
package app.lianxu.independent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.withSave
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class StickerFrame(val bitmap:Bitmap?,val movie:Movie?,val animated:Boolean=false)

private class StickerView(context:Context):View(context){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val visibleRect=Rect()
    private val bitmapRect=Rect()
    var frame:StickerFrame?=null
        set(value){if(field!==value){field=value;invalidate()}}
    init{setLayerType(LAYER_TYPE_SOFTWARE,null)}
    override fun onDraw(canvas:Canvas){
        val art=frame?:return
        if(!isShown || !getLocalVisibleRect(visibleRect))return
        val b=art.bitmap;val m=art.movie
        val w=b?.width?:m?.width()?:return;val h=b?.height?:m?.height()?:return
        val scale=minOf(width/w.toFloat(),height/h.toFloat())
        canvas.withSave {
            translate((width-w*scale)/2,(height-h*scale)/2);scale(scale,scale)
            if(b!=null){bitmapRect.set(0,0,w,h);drawBitmap(b,null,bitmapRect,paint)}
            if(m!=null){
                val duration=m.duration()
                if(art.animated && duration>0)m.setTime((SystemClock.uptimeMillis()%duration).toInt())
                m.draw(this,0f,0f,paint)
                if(art.animated && duration>0)postInvalidateDelayed(32L)
            }
        }
    }
}

@Composable internal fun StickerArt(store:Store,hash:String,description:String,modifier:Modifier,side:Int=240){
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val state by lifecycle.currentStateAsState()
    var visible by remember(hash){mutableStateOf(false)}
    val active=visible && state.isAtLeast(Lifecycle.State.STARTED)
    val data by produceState<StickerFrame?>(null,store,hash,side,active){
        value=null
        if(active)value=withContext(Dispatchers.IO){
            runCatching{
                val file=Stickers.file(store,hash);val info=Stickers.info(store.readableDatabase,hash)
                if(info.mime=="image/gif")StickerFrame(null,requireNotNull(Movie.decodeFile(file.path)),info.frames>1)
                else StickerFrame(ImagePixels.preview(ImageSource(file),side),null)
            }.getOrNull()
        }
    }
    AndroidView(factory=::StickerView,modifier=modifier.onGloballyPositioned {
        val rect=it.boundsInWindow();visible=rect.width>0f && rect.height>0f
    }.semantics{contentDescription=description},update={it.frame=data})
}
