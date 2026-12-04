package app.lianxu.independent

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.net.toUri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import android.os.PowerManager

internal fun backgroundSteps(manufacturer:String,brand:String):String {
    val steps=when(GuideBrand.detect(manufacturer,brand)){
        GuideBrand.HUAWEI->"在设置中搜索「应用启动管理」，找到本应用并关闭自动管理。\n打开「允许自启动」和「允许后台活动」。"
        GuideBrand.XIAOMI->"在本应用的应用详情中打开「自启动」。\n进入「省电策略」，选择「无限制」。"
        GuideBrand.OPPO->"在设置中搜索「自启动管理」，允许本应用自启动。\n到本应用的耗电管理，允许后台运行。"
        GuideBrand.VIVO->"在权限管理中找到「自启动」，选中本应用。\n在电池设置中搜索「后台耗电管理」，允许本应用后台运行。"
        GuideBrand.SAMSUNG->"打开本应用的详情，进入「电池」并选择「不受限制」。\n在后台使用限制中，检查本应用是否在休眠应用列表。"
        GuideBrand.OTHER->"打开本应用的应用详情，点「电池」或「应用耗电量」，允许后台运行。\n若系统另外提供「自启动」，也可在那里开启。"
    }
    return steps+"\n如有电池优化名单，找到本应用并设为不受限制。菜单名随系统版本略有不同。"
}
@Composable internal fun ContactBatteryGuide(close:()->Unit){
    val context=LocalContext.current
    var unavailable by remember{mutableStateOf(false)}
    fun details()=runCatching{context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,"package:${context.packageName}".toUri()))}.isSuccess
    val power=context.getSystemService(PowerManager::class.java)
    var allowed by remember { mutableStateOf(power.isIgnoringBatteryOptimizations(context.packageName)) }
    OnGuideResume { allowed=power.isIgnoringBatteryOptimizations(context.packageName) }
    val steps=GuideSteps(GuideBrand.detect(Build.MANUFACTURER,Build.BRAND).label,
        backgroundSteps(Build.MANUFACTURER,Build.BRAND).lines().take(2))
    SystemGuideSheet("让角色有机会按约定联系你","不同手机默认限制后台运行，按下面 2 步核对一次即可",
        if(allowed) "已设为不受电池限制" else "当前可能受系统省电限制",allowed,steps,
        "companion-background-hint","companion-background-close","去开电池不受限制","battery-guide-primary",close,{
            unavailable=!runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }.isSuccess && !details()
        }) {
        GuideSecondary("打开应用详情（自启动 / 后台）",Modifier.fillMaxWidth()) { unavailable=!details() }
        if(unavailable) Text("请从手机设置中搜索本应用，打开应用详情。",color=Muted,style=MaterialTheme.typography.bodySmall)
    }
}
