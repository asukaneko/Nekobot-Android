package app.lianxu.independent

import android.content.Context
import android.os.Build

/** Read actual installed metadata; a failed lookup must not masquerade as a fabricated version. */
internal data class InstalledBuild(val packageName:String,val versionName:String,val versionCode:Long) {
    internal val releaseName get() = versionName.substringBefore("-test.").substringBefore('+')
    internal val testNumber get() = versionName.substringAfter("-test.", "").substringBefore('+').takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
    internal val versionLabel get() = "v$releaseName" + (testNumber?.let { " · 测试 $it" } ?: "")
    companion object {
        @Suppress("DEPRECATION")
        fun read(context:Context):InstalledBuild {
            val info=context.packageManager.getPackageInfo(context.packageName,0)
            val code=if(Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong()
            return InstalledBuild(context.packageName,info.versionName.orEmpty(),code)
        }
    }
}

internal object AppInformation {
    const val AUTHOR="姜小星"
    const val LICENSE="GPL-3.0-only"
    const val LICENSE_URL="https://github.com/Jiang-Xiaoxing/Lianxu/blob/main/LICENSE"
    const val NOTICES_URL="https://github.com/Jiang-Xiaoxing/Lianxu/blob/main/THIRD_PARTY_NOTICES.md"
}
