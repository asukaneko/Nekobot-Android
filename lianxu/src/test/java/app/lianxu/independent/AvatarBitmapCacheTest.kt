package app.lianxu.independent

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AvatarBitmapCacheTest {
    private class FakeBitmap(val label:Int):ImageBitmap {
        override val width=1
        override val height=1
        override val config=ImageBitmapConfig.Argb8888
        override val colorSpace=androidx.compose.ui.graphics.colorspace.ColorSpaces.Srgb
        override val hasAlpha=false
        override fun prepareToDraw(){}
        override fun readPixels(buffer:IntArray,startX:Int,startY:Int,width:Int,height:Int,bufferOffset:Int,stride:Int){}
    }
    private class Bucket:BucketBase() {
        val map=LinkedHashMap<AvatarCacheKey,ImageBitmap>()
        override fun get(key:AvatarCacheKey)=map[key]
        override fun put(key:AvatarCacheKey,value:ImageBitmap){map[key]=value}
    }
    private abstract class BucketBase:AvatarBitmapCache.Bucket
    @After fun restore(){AvatarBitmapCache.installForTest(null)}

    @Test fun identicalReferenceAndTargetHitWithoutDecodingAgain(){
        val bucket=Bucket();AvatarBitmapCache.installForTest(bucket)
        val bytes=byteArrayOf(1,2,3);var decodes=0
        val first=AvatarBitmapCache.getOrDecode(bytes,32){_,_->decodes++;FakeBitmap(1)}
        val second=AvatarBitmapCache.getOrDecode(bytes,32){_,_->decodes++;FakeBitmap(2)}
        assertSame(first,second);assertEquals(1,decodes);assertEquals(1,bucket.map.size)
    }

    @Test fun differentTargetsAndNewByteArraysStayIndependent(){
        val bucket=Bucket();AvatarBitmapCache.installForTest(bucket)
        val bytes=byteArrayOf(1,2,3);var decodes=0
        val small=AvatarBitmapCache.getOrDecode(bytes,32){_,_->decodes++;FakeBitmap(decodes)}
        val large=AvatarBitmapCache.getOrDecode(bytes,88){_,_->decodes++;FakeBitmap(decodes)}
        assertNotSame(small,large);assertEquals(2,decodes);assertEquals(2,bucket.map.size)
        val replacement=bytes.copyOf()
        val fresh=AvatarBitmapCache.getOrDecode(replacement,32){_,_->decodes++;FakeBitmap(decodes)}
        assertEquals(3,decodes);assertNotSame(small,fresh);assertEquals(3,bucket.map.size)
        // Evicted/old values stay object-referenced; the cache never recycles a shared bitmap.
        val values=bucket.map.values.toList()
        bucket.map.clear()
        assertTrue(values.all{it is FakeBitmap&&it.width==1})
    }

    @Test fun nullDecodeIsNotCachedAndKeyHashUsesIdentity(){
        val bucket=Bucket();AvatarBitmapCache.installForTest(bucket)
        val bytes=byteArrayOf(1);var decodes=0
        assertNull(AvatarBitmapCache.getOrDecode(bytes,32){_,_->decodes++;null})
        assertNull(AvatarBitmapCache.getOrDecode(bytes,32){_,_->decodes++;null})
        assertEquals(2,decodes);assertTrue(bucket.map.isEmpty())
        val same=AvatarCacheKey(bytes,32);val other=AvatarCacheKey(bytes.copyOf(),32)
        assertEquals(same,AvatarCacheKey(bytes,32));assertEquals(same.hashCode(),AvatarCacheKey(bytes,32).hashCode())
        assertNotEquals(same,other);assertNotEquals(same,AvatarCacheKey(bytes,88))
    }
}
