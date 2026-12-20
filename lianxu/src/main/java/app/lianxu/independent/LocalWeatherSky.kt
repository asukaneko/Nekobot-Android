package app.lianxu.independent

import androidx.core.content.edit
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume

internal data class WeatherReading(val weatherCode:Int,val isDay:Boolean){
    val sky get()=when(weatherCode){
        0,1->if(isDay)MoodSky.HAPPY else MoodSky.MISSING
        2,3,45,48->MoodSky.CALM
        in 71..77,in 85..86->MoodSky.SNOW
        in 51..67,in 80..82,in 95..99->MoodSky.HURT
        else->MoodSky.CALM
    }
}

internal object LocalWeatherSky{
    const val ENABLED="weather-sky-enabled"
    const val TTL=2L*60*60*1000
    fun prefs(context:Context)=context.getSharedPreferences("local-weather-sky",Context.MODE_PRIVATE)
    fun granted(context:Context)=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED

    suspend fun resolve(enabled:Boolean,granted:Boolean,now:Long,cachedAt:Long,cached:WeatherReading?,
                        fetch:suspend ()->WeatherReading?,save:(WeatherReading)->Unit):WeatherReading?{
        if(!enabled || !granted)return null
        if(cached!=null && now-cachedAt in 0 until TTL)return cached
        return try{fetch()?.also(save)}catch(e:CancellationException){throw e}catch(_:Exception){null}
    }

    suspend fun read(context:Context):WeatherReading?=withContext(Dispatchers.IO){
        val p=prefs(context)
        val now=AppServices.companionClock()
        resolve(p.getBoolean(ENABLED,false),granted(context),now,p.getLong("fetchedAt",0L),
            if(p.contains("weatherCode"))WeatherReading(p.getInt("weatherCode",0),p.getBoolean("isDay",true))else null,
            {AppServices.weatherProvider(context)}){
            p.edit { putInt("weatherCode",it.weatherCode);putBoolean("isDay",it.isDay);putLong("fetchedAt",now) }
        }
    }

    suspend fun fetch(context:Context):WeatherReading?=withContext(Dispatchers.IO){
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED)return@withContext null
        val manager=context.getSystemService(LocationManager::class.java)?:return@withContext null
        val providers=buildList{
            if(Build.VERSION.SDK_INT>=31)add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        val cached=providers.mapNotNull{p->runCatching{manager.getLastKnownLocation(p)}.getOrNull()}.maxByOrNull{it.time}
        val liveProvider=providers.firstOrNull{it!=LocationManager.PASSIVE_PROVIDER && runCatching{manager.isProviderEnabled(it)}.getOrDefault(false)}
        val location=cached ?: liveProvider?.let{provider->withTimeoutOrNull(6000){
            suspendCancellableCoroutine<Location?>{continuation->
                val signal=android.os.CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                LocationManagerCompat.getCurrentLocation(manager,provider,signal,ContextCompat.getMainExecutor(context)){
                    continuation.resume(it)
                }
            }
        }} ?: return@withContext null
        val lat=String.format(Locale.US,"%.2f",location.latitude)
        val lon=String.format(Locale.US,"%.2f",location.longitude)
        val url=URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=weather_code,is_day")
        val connection=url.openConnection() as HttpsURLConnection
        try{
            connection.connectTimeout=6000
            connection.readTimeout=6000
            connection.instanceFollowRedirects=false
            if(connection.responseCode!=200)return@withContext null
            val current=connection.inputStream.bufferedReader().use{JSONObject(it.readText()).getJSONObject("current")}
            val day=current.getInt("is_day")
            if(day !in 0..1)return@withContext null
            WeatherReading(current.getInt("weather_code"),day==1)
        }finally{connection.disconnect()}
    }
}
