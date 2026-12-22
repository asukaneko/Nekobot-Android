package app.lianxu.independent

import androidx.core.content.edit

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.util.Locale

internal enum class GuideBrand(val label:String,vararg val names:String) {
    XIAOMI("小米 / 红米","xiaomi","redmi","poco"), HUAWEI("华为 / 荣耀","huawei","honor"),
    OPPO("OPPO / 一加","oppo","oneplus","realme"), VIVO("vivo / iQOO","vivo","iqoo"),
    SAMSUNG("三星","samsung"), OTHER("通用 Android");

    companion object {
        fun detect(manufacturer:String,brand:String):GuideBrand {
            val names=setOf(manufacturer.trim().lowercase(Locale.ROOT),brand.trim().lowercase(Locale.ROOT))
            return entries.firstOrNull { family -> family.names.any { it in names } } ?: OTHER
        }
    }
}

internal fun bannerGuide(manufacturer:String,brand:String):GuideSteps {
    val family=GuideBrand.detect(manufacturer,brand)
    val lines=when(family) {
        GuideBrand.XIAOMI -> listOf("进入「角色新消息」，打开「悬浮通知」和「锁屏通知」。","如需隐藏锁屏正文，在「通知总设置」中关闭「显示通知详情」。")
        GuideBrand.HUAWEI -> listOf("进入「角色新消息」，打开「横幅」和「锁屏通知」。","如需隐藏锁屏正文，在「通知总设置」中开启「隐藏通知内容」。")
        GuideBrand.OPPO -> listOf("进入「角色新消息」，打开「横幅通知」和「锁屏通知」。","如需隐藏锁屏正文，在锁屏通知选项里关闭「显示通知详情」。")
        GuideBrand.VIVO -> listOf("进入「角色新消息」，打开「顶部预览 / 悬浮通知」和「锁屏显示」。","如需隐藏锁屏正文，在通知管理里关闭「锁屏显示详情」。")
        GuideBrand.SAMSUNG -> listOf("进入「角色新消息」，开启「允许通知」和「显示为弹出窗口」。","如需隐藏锁屏正文，在锁屏通知里关闭「显示内容」。")
        GuideBrand.OTHER -> listOf("进入「角色新消息」，确认「重要程度」为高，并打开「在屏幕上弹出」。","如需隐藏锁屏正文，在锁屏通知设置中关闭「显示通知内容」。")
    }
    return GuideSteps(family.label,lines)
}

internal enum class BannerNotificationStatus(val label:String,val hint:String) {
    APP_DISABLED("本应用通知权限未开启 · 需先打开","未开启 ›"), CHANNEL_BLOCKED("「角色新消息」通道已关闭","未开启 ›"),
    CHANNEL_LOW_IMPORTANCE("「角色新消息」当前非高优先级","非高优先级 ›"), READY("通知权限已开启 · 可直接测试","设置指引 ›");

    val canTest get() = this == READY || this == CHANNEL_LOW_IMPORTANCE

    companion object {
        fun classify(enabled:Boolean,importance:Int) = when {
            !enabled -> APP_DISABLED
            importance == NotificationManager.IMPORTANCE_NONE -> CHANNEL_BLOCKED
            importance < NotificationManager.IMPORTANCE_HIGH -> CHANNEL_LOW_IMPORTANCE
            else -> READY
        }

        fun read(context:Context):BannerNotificationStatus {
            val manager=context.getSystemService(NotificationManager::class.java)
            MessageNotifications.ensureChannel(manager)
            val granted=Build.VERSION.SDK_INT<33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
            val importance=manager.getNotificationChannel(CompanionNotifications.CHANNEL)?.importance ?: NotificationManager.IMPORTANCE_NONE
            return classify(granted && manager.areNotificationsEnabled(),importance)
        }
    }
}

@Composable internal fun MessageBannerEntry(toolbox:Boolean) {
    val context=LocalContext.current
    var status by remember { mutableStateOf(BannerNotificationStatus.read(context)) }
    var show by rememberSaveable { mutableStateOf(false) }
    var awaitingSettings by rememberSaveable { mutableStateOf(false) }
    var disablingFromSettings by rememberSaveable { mutableStateOf(false) }
    var awaitingPermission by rememberSaveable { mutableStateOf(false) }
    val prefs=remember(context) { context.getSharedPreferences("lianxu-notification-permissions",Context.MODE_PRIVATE) }
    val ink=remember { InkAction() }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        status=BannerNotificationStatus.read(context)
        ink.requested=true.takeIf { awaitingPermission && status!=BannerNotificationStatus.APP_DISABLED }
        if (awaitingPermission && status!=BannerNotificationStatus.APP_DISABLED) show=true
        awaitingPermission=false
    }
    fun enable(fromSwitch:Boolean) {
        if(Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("asked",false)) {
            prefs.edit { putBoolean("asked", true) }
            awaitingPermission=fromSwitch
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            awaitingSettings=fromSwitch
            openNotificationSettings(context)
        }
    }
    OnGuideResume {
        val previous=status
        status=BannerNotificationStatus.read(context)
        if(awaitingSettings && status!=BannerNotificationStatus.APP_DISABLED) show=true
        if((awaitingSettings || disablingFromSettings) && (status==BannerNotificationStatus.APP_DISABLED)!=(previous==BannerNotificationStatus.APP_DISABLED)){
            ink.requested=status!=BannerNotificationStatus.APP_DISABLED
        }
        awaitingSettings=false
        disablingFromSettings=false
    }
    if(toolbox) CompanionSwitchRow("允许消息通知",CompanionHints.NOTIFY,"companion-notification",
        status!=BannerNotificationStatus.APP_DISABLED,true,ink) { want ->
        if(want) enable(true) else {disablingFromSettings=true;openNotificationSettings(context)}
    }
    HorizontalDivider(color=Line,thickness=.5.dp)
    Row(Modifier.fillMaxWidth().clickable { show=true }.testTag(if(toolbox)"toolbox-banner-settings" else "contact-banner-settings")
        .padding(horizontal=if(toolbox) 16.dp else 0.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text("顶部横幅与锁屏显示",style=MaterialTheme.typography.titleSmall,color=Ink)
            Text(if(toolbox)"让新消息像微信一样弹出正文" else "没弹出横幅时按机型核对",style=MaterialTheme.typography.bodySmall,color=Muted)
        }
        Text(status.hint,style=MaterialTheme.typography.labelMedium,color=if(status==BannerNotificationStatus.READY) GreenText else GuideWarning)
    }
    if(show) MessageBannerGuide(status,close={show=false},enable={enable(false)})
}

@Composable private fun MessageBannerGuide(status:BannerNotificationStatus,close:()->Unit,enable:()->Unit) {
    val context=LocalContext.current
    var feedback by remember(status) { mutableStateOf("") }
    val disabled=status==BannerNotificationStatus.APP_DISABLED
    SystemGuideSheet("顶部横幅通知","按手机品牌核对通知设置，再发一条测试消息。",status.label,status==BannerNotificationStatus.READY,
        bannerGuide(Build.MANUFACTURER,Build.BRAND),"banner-guide-sheet","banner-guide-close",
        if(disabled) "先去开启本应用通知权限" else "去打开「角色新消息」设置","banner-guide-primary",close,{
            if(disabled) enable() else {
                MessageNotifications.ensureChannel(context.getSystemService(NotificationManager::class.java))
                openNotificationSettings(context,CompanionNotifications.CHANNEL)
            }
        }) {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            GuideSecondary("发条测试横幅",Modifier.weight(1f).testTag("banner-guide-test"),status.canTest) {
                feedback=if(MessageNotifications.postTestBanner(context)) "已发出测试横幅，留意屏幕顶部是否弹出；没弹出请点上方按钮核对开关。"
                    else "测试通知未发出，请核对通知设置后再试。"
            }
            GuideSecondary("通知总设置",Modifier.weight(1f).testTag("banner-guide-app-settings")) { openNotificationSettings(context) }
        }
        if(feedback.isNotEmpty()) Text(feedback,color=Muted,style=MaterialTheme.typography.bodySmall)
    }
}
