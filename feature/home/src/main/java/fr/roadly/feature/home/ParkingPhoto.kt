package fr.roadly.feature.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import fr.roadly.core.data.repository.ParkedVehicle
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ParkingPhoto(vehicle: ParkedVehicle, save: (Long, String?) -> Unit) {
    var pending by rememberSaveable { mutableStateOf<Long?>(null) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        val at = pending
        pending = null
        if (at != null && bitmap != null) scope.launch {
            val encoded = withContext(Dispatchers.Default) {
                val out = ByteArrayOutputStream()
                if (bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out) && out.size() <= 100_000)
                    Base64.getEncoder().encodeToString(out.toByteArray()) else null
            }
            if (encoded == null) failed = true else save(at, encoded)
        }
    }
    val photo by produceState<Bitmap?>(null, vehicle.thumbnail) {
        value = null
        val data = vehicle.thumbnail ?: return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching { Base64.getDecoder().decode(data).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()
        }
    }
    photo?.let { Image(it.asImageBitmap(), "Repère de stationnement", Modifier.fillMaxWidth().height(128.dp)) }
    if (failed) Text("Impossible de prendre la photo sur cet appareil.")
    if (vehicle.thumbnail != null) {
        GlassButton("Supprimer la photo", onClick = { save(vehicle.savedAtEpochMs, null) },
            style = GlassButtonStyle.Secondary, modifier = Modifier.fillMaxWidth())
    } else {
        GlassButton("Photographier le stationnement", onClick = {
            failed = false
            pending = vehicle.savedAtEpochMs
            try {
                camera.launch(null)
            } catch (_: android.content.ActivityNotFoundException) {
                failed = true
            } catch (_: SecurityException) {
                failed = true
            }
        }, style = GlassButtonStyle.Secondary, modifier = Modifier.fillMaxWidth())
    }
}
