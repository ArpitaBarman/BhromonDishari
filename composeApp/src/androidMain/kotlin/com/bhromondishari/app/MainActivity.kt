package com.bhromondishari.app

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.bhromondishari.app.db.ProfileDatabase
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.BufferedSink
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

class BhromondishariApplication : Application() {
    internal val profiles by lazy {
        val driver = AndroidSqliteDriver(
            schema = ProfileDatabase.Schema,
            context = this,
            name = "device_profiles.db",
            useNoBackupDirectory = true,
        )
        ProfileRepository(ProfileDatabase(driver), AndroidPasswordSecurity)
    }
    internal val keys by lazy { AndroidCourseKeyStore(this) }

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        // MapLibre forwards the response's cache headers and validators to its native cache.
        HttpRequestUtil.setOkHttpClient(
            OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .addInterceptor { chain ->
                    val request = chain.request().newBuilder()
                        .header("User-Agent", "Bhromondishari/1.0 (com.bhromondishari.app; Android)")
                        .build()
                    chain.proceed(request)
                }
                .build(),
        )
    }
}

class MainActivity : ComponentActivity() {
    private val model by viewModels<TravelViewModel> {
        viewModelFactory {
            initializer { TravelViewModel(application as BhromondishariApplication) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(model.controller) }
    }
}

private class TravelViewModel(application: BhromondishariApplication) : ViewModel() {
    private val client = HttpClient(OkHttp) {
        followRedirects = false
        expectSuccess = false
        install(HttpTimeout) {
            requestTimeoutMillis = 25_000
            connectTimeoutMillis = 10_000
            socketTimeoutMillis = 20_000
        }
        engine {
            config {
                followRedirects(false)
                followSslRedirects(false)
                retryOnConnectionFailure(false)
                addInterceptor { chain ->
                    val request = chain.request()
                    val body = request.body
                    // Also prevent response-driven reposts such as a 503 with Retry-After: 0.
                    val outgoing = if (request.method == "POST" && body != null) {
                        request.newBuilder().post(SingleUseBody(body)).build()
                    } else {
                        request
                    }
                    chain.proceed(outgoing)
                }
            }
        }
    }

    val controller = AppController(
        application.profiles,
        CourseClient(client),
        application.keys,
        viewModelScope,
    )

    override fun onCleared() {
        client.close()
    }
}

private class SingleUseBody(private val delegate: RequestBody) : RequestBody() {
    override fun contentType() = delegate.contentType()
    override fun contentLength() = delegate.contentLength()
    override fun isOneShot() = true
    override fun writeTo(sink: BufferedSink) = delegate.writeTo(sink)
}