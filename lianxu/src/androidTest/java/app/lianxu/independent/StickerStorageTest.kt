package app.lianxu.independent

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class StickerStorageTest {
    @Test fun gifCompositesPartialFramesAndRestoresTransparentArea(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val data=android.util.Base64.decode("R0lGODlhEAAQAIEAAAAAAP8AAAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQFDAAAACwAAAAAEAAQAAAIJwABCBxIsKDBgwgTKkwYoGGAhQAcPlwoEWJFig4hatzIsaPHjyADAgAh+QQNEAAAACwAAAQACQAFAIEAAAAA/wAAAAAAAAAIFgABCBQYoGCAgQQNIgRg8CDChgsbBgQAIfkECAoAAAAsCwAEAAQABQCBAAAAAAD/AAAAAAAACAkAAwgcSLBgwYAAOw==",0)
        val file=java.io.File.createTempFile("animated-",".gif",ctx.cacheDir)
        val sheet=java.io.File.createTempFile("samples-",".png",ctx.cacheDir)
        try{
            file.writeBytes(data)
            val info=StickerMedia.inspect(file);assertEquals(3,info.frames)
            assertEquals("image/png",StickerMedia.wire(file,info,sheet,"取样").mime)
            val b=android.graphics.BitmapFactory.decodeFile(sheet.path)
            try {
                assertEquals(48,b.width)
                for(offset in listOf(0,16,32))assertEquals(android.graphics.Color.RED,b.getPixel(offset+1,5))
                assertEquals(android.graphics.Color.GREEN,b.getPixel(16+6,5))
                assertEquals(0,b.getPixel(32+6,5))
                assertEquals(android.graphics.Color.BLUE,b.getPixel(32+12,5))
            }finally{b.recycle()}
            file.writeBytes(data.copyOf(15));assertTrue(runCatching{StickerMedia.inspect(file)}.isFailure)
        }finally{file.delete();sheet.delete()}
    }
    @Test fun singleFrameGifSendsOnePngAndConcurrentImportsPublishOnce() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val store=Store(ctx,"single-"+UUID.randomUUID()+".db")
        val file=java.io.File.createTempFile("single-",".gif",ctx.cacheDir)
        val sheet=java.io.File.createTempFile("sheet-",".png",ctx.cacheDir)
        val pool=java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val bytes=android.util.Base64.decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7",0)
            file.writeBytes(bytes)
            val info=StickerMedia.inspect(file)
            assertEquals(1,info.frames)
            assertEquals("image/png",StickerMedia.wire(file,info,sheet,"静态").mime)
            val b=android.graphics.BitmapFactory.decodeFile(sheet.path)
            assertEquals(1,b.width);assertEquals(1,b.height);b.recycle()
            val ready=java.util.concurrent.CountDownLatch(1)
            val results=List(4){pool.submit<Boolean>{ready.await();Stickers.add(store,bytes.inputStream())}}
            ready.countDown()
            assertEquals(1,results.count{it.get(10,java.util.concurrent.TimeUnit.SECONDS)})
            assertEquals(1,Stickers.list(store.readableDatabase).size)
            assertEquals(1,Stickers.directory(store).listFiles()?.size)
        } finally {pool.shutdownNow();sheet.delete();file.delete();Stickers.directory(store).deleteRecursively();store.close();ctx.deleteDatabase(store.databaseName)}
    }

    @Test fun upgradeDedupOrderingAndHistoryLifetime() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val name="sticker-"+UUID.randomUUID()+".db"
        val store=Store(ctx,name)
        try {
            val db=store.writableDatabase
            listOf("message_stickers","sticker_library","sticker_assets").forEach{db.execSQL("DROP TABLE $it")}
            db.execSQL("INSERT INTO friends(id,name,bio,prompt,tone) VALUES('previous','已有角色','','',0)")
            db.execSQL("INSERT INTO messages(friend_id,body,mine,created) VALUES('previous','升级前原话',1,123)")
            db.version=23;store.close()
            val upgraded=store.writableDatabase
            assertEquals(28,upgraded.version)
            assertEquals("升级前原话",upgraded.rawQuery("SELECT body FROM messages WHERE friend_id='previous'",null).use{it.moveToFirst();it.getString(0)})
            fun picture(color:Int):ByteArray {
                val b=Bitmap.createBitmap(12,10,Bitmap.Config.ARGB_8888);b.eraseColor(color)
                return ByteArrayOutputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it);b.recycle();it.toByteArray()}
            }
            val first=picture(-65536);assertTrue(Stickers.add(store,first.inputStream()))
            assertFalse(Stickers.add(store,first.inputStream()))
            assertTrue(Stickers.add(store,picture(-16711936).inputStream()))
            val item=Stickers.list(upgraded).last()
            Stickers.move(upgraded,setOf(item.id));assertEquals(item.id,Stickers.list(upgraded).first().id)
            assertTrue(Stickers.update(upgraded,item,"捂脸"));assertFalse(Stickers.update(upgraded,item,"覆盖",true))
            upgraded.execSQL("INSERT INTO friends(id,name,bio,prompt,tone) VALUES('role','角色','','',0)")
            upgraded.execSQL("INSERT INTO messages(friend_id,body,mine,created) VALUES('role','',1,1)")
            val id=upgraded.rawQuery("SELECT last_insert_rowid()",null).use{it.moveToFirst();it.getLong(0)}
            val snap=StickerSnapshot(item.hash,"捂脸","manual");Stickers.attach(upgraded,"role",id,snap)
            Stickers.remove(store,setOf(item.id))
            assertEquals(snap,Stickers.snapshot(upgraded,id));assertTrue(Stickers.file(store,item.hash).exists())
            upgraded.delete("messages","id=?",arrayOf(id.toString()));Stickers.collect(store)
            assertFalse(Stickers.file(store,item.hash).exists())
        }finally{Stickers.directory(store).deleteRecursively();store.close();ctx.deleteDatabase(name)}
    }
}
