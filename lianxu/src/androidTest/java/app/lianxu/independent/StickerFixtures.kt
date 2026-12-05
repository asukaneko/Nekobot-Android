package app.lianxu.independent

import android.graphics.*
import java.io.ByteArrayOutputStream

internal object StickerFixtures {
    val gif get()=android.util.Base64.decode("R0lGODlhIAAgAIEAAOzWoVREMgAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQIDAAAACwAAAAAIAAgAAAITQABCBxIsKDBgwgTKlzIsKHDhxAjSpxIsaLFhAEyXiSYsaPGjR47ggwp0iLJkhVPfjRJciOAky4FooxJs6bNmzhz6tzJs6fPn0CDFgwIACH5BAgMAAAALAAAAAAgACAAgezWoVREMgAAAAAAAAhMAAEIHEiwoMGDCBMqXMiwocOHECNKnEixokWJATJeJJixo8aNHjuCDCnSIsmSFU9+NElyI4CTLgWijEmzps2bOHPq3Mmzp8+fQHsGBAAh+QQIDAAAACwAAAAAIAAgAIHs1qFURDIAAAAAAAAITAABCBxIsKDBgwgTKlzIsKHDhxAjSpxIsaLFiwQDaMQ4UKPHjRg/egwpcqTFkiYrogR5siRHlBwFpoxJs6bNmzhz6tzJs6fPn0BpBgQAOw==",android.util.Base64.DEFAULT)
    // One frame keeps the collection-management fixture still while Espresso waits for the UI.
    val stillGif get()=android.util.Base64.decode("R0lGODlhIAAgAIEAAOzWoVREMgAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQADAAAACwAAAAAIAAgAEAITQABCBxIsKDBgwgFBliYsGHDhQEcSpxIsaLFhBAzMrzIsaPHjyBDOtS4MSTJiCJTqlzJsqXLlzBZnhR5sqTHmihBzozJs6fPn0CDigwIADs=",0)
    fun png(emoji:String,caption:String,bg:Int):ByteArray{
        val b=Bitmap.createBitmap(180,180,Bitmap.Config.ARGB_8888)
        val c=Canvas(b);c.drawColor(bg)
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{textAlign=Paint.Align.CENTER;textSize=99f}
        c.drawText(emoji,90f,116f,p)
        p.textSize=24f;p.color=Color.rgb(59,52,46);p.typeface=Typeface.DEFAULT_BOLD
        c.drawText(caption,90f,158f,p)
        return ByteArrayOutputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it);b.recycle();it.toByteArray()}
    }
}
