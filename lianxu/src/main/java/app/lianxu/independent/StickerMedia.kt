@file:Suppress("DEPRECATION")
package app.lianxu.independent

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import java.io.File
import java.io.RandomAccessFile

data class StickerInfo(val mime:String,val width:Int,val height:Int,val frames:Int)
internal object StickerMedia {
    const val MAX_BYTES = 20_000_000L
    private const val GIF_PIXELS = 1_048_576L

    fun inspect(file:File):StickerInfo {
        require(file.length() in 1..MAX_BYTES) { "表情文件需在 20 MB 以内" }
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeFile(file.path,bounds)
        if(bounds.outMimeType!="image/gif") {
            val i=ChatImages.inspect(ImageSource(file))
            ImagePixels.preview(ImageSource(file),128).recycle()
            return StickerInfo(i.mime,i.width,i.height,1)
        }
        val info=gif(file)
        requireNotNull(Movie.decodeFile(file.path)) { "GIF 无法解码" }
        return info
    }

    /** Validate frame bounds and limit native decoder work before handing it the GIF. */
    private fun gif(file:File):StickerInfo = RandomAccessFile(file,"r").use { input ->
        fun byte()=input.readUnsignedByte()
        fun word()=byte() or (byte() shl 8)
        fun skip(count:Int) {
            val end=input.filePointer+count
            require(end<=input.length()) { "GIF 数据不完整" }
            input.seek(end)
        }
        fun blocks() { while(true){ val size=byte(); if(size==0)return; skip(size) } }
        val magic=ByteArray(6).also(input::readFully).toString(Charsets.US_ASCII)
        require(magic=="GIF87a" || magic=="GIF89a")
        val width=word(); val height=word()
        val pixels=width.toLong()*height
        require(width>0 && height>0 && pixels<=GIF_PIXELS) { "GIF 画布过大" }
        fun palette(flags:Int) { if(flags and 128!=0) skip(3*(2 shl (flags and 7))) }
        val flags=byte(); skip(2); palette(flags)
        var frames=0
        while(true) {
            when(byte()){
                0x3b -> break
                0x21 -> if(byte()==0xf9){
                    require(byte()==4);skip(4);require(byte()==0)
                }else blocks()
                0x2c -> {
                    val x=word();val y=word();val w=word();val h=word()
                    require(w>0 && h>0 && x+w<=width && y+h<=height)
                    require(frames<400 && pixels*(frames+1)<=32_000_000L) { "GIF 帧数或解码工作量过大" }
                    frames++
                    palette(byte());require(byte() in 2..8);blocks()
                }
                else -> error("GIF 帧资料损坏")
            }
        }
        require(frames>0)
        StickerInfo("image/gif",width,height,frames)
    }

    /** Native GIF compositing resolves local rectangles, transparency and disposal before sampling. */
    fun wire(file:File,info:StickerInfo,cache:File,description:String):WireImage {
        if(info.mime!="image/gif")return WireImage.file(info.mime,file,description)
        val movie=requireNotNull(Movie.decodeFile(file.path))
        val end=(movie.duration()-1).coerceAtLeast(0)
        // Skia may keep the preceding frame at an exact transition. Sample inside each interval.
        val targets=listOf(0,end/2,end).distinct()
        val scale=minOf(1f,480f/maxOf(info.width,info.height))
        val w=(info.width*scale).toInt().coerceAtLeast(1);val h=(info.height*scale).toInt().coerceAtLeast(1)
        val frames=mutableListOf<Bitmap>()
        try {
            targets.forEach { t ->
                movie.setTime(t.coerceAtMost(end))
                val frame=createBitmap(w,h,Bitmap.Config.ARGB_8888)
                val canvas=Canvas(frame);canvas.scale(scale,scale);movie.draw(canvas,0f,0f)
                if(frames.any { it.sameAs(frame) })frame.recycle() else frames+=frame
            }
            val sheet=createBitmap(w*frames.size,h,Bitmap.Config.ARGB_8888)
            try {
                val canvas=Canvas(sheet)
                frames.forEachIndexed { index,b ->canvas.drawBitmap(b,index*w.toFloat(),0f,null) }
                cache.outputStream().use { check(sheet.compress(Bitmap.CompressFormat.PNG,100,it)) }
            } finally { sheet.recycle() }
            return WireImage.file("image/png",cache,"$description（GIF 取样，从左到右按时间排列）")
        } finally { frames.forEach { it.recycle() } }
    }
}
