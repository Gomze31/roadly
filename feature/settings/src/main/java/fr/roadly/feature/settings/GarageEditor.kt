package fr.roadly.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.roadly.core.map.DriveOverlay
import fr.roadly.core.model.BodyPaint
import fr.roadly.core.model.Garage

@Composable
internal fun GarageEditor(vm: SettingsViewModel) {
    val stored by vm.garage.collectAsStateWithLifecycle(null)
    val base = stored ?: return
    var style by remember(base) { mutableStateOf(base) }
    val overlay = remember { DriveOverlay() }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("EcoSport · silhouette 3D", style = MaterialTheme.typography.titleLarge)
        Canvas(Modifier.fillMaxWidth().height(162.dp)) {
            overlay.suv(drawContext.canvas.nativeCanvas, center.x, center.y, 0f, 3.1f * density,
                paint = style.paint.rgb ?: 0xff2289ea.toInt(), garage = style)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BodyPaint.entries.forEach { color ->
                FilterChip(style.paint == color, { style = style.copy(paint = color) }, { Text(color.label) })
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fr.roadly.core.model.SuvTrim.entries.forEach { trim ->
                FilterChip(style.trim == trim, { style = style.copy(trim = trim) }, { Text(trim.label) })
            }
        }
        FilterChip(style.contrastRoof, { style = style.copy(contrastRoof = !style.contrastRoof) }, { Text("Toit noir contrasté") })
        FilterChip(style.spare, { style = style.copy(spare = !style.spare) }, { Text("Roue de secours extérieure") })
        FilterChip(style.tinted, { style = style.copy(tinted = !style.tinted) }, { Text("Vitres teintées") })
        FilterChip(style.rails, { style = style.copy(rails = !style.rails) }, { Text("Barres de toit") })
        FilterChip(style.darkRims, { style = style.copy(darkRims = !style.darkRims) }, { Text("Jantes graphite") })
        OutlinedTextField(style.plate, { style = style.copy(plate = Garage.clean(it)) }, singleLine = true,
            label = { Text("Plaque fictive facultative") })
        Button(onClick = { vm.saveGarage(style) }, enabled = style != base) { Text("Enregistrer le SUV") }
    }
}
