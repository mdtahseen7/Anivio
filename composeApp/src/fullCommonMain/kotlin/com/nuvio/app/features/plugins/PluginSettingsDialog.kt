package com.nuvio.app.features.plugins

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogOptions
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.openPageFrosted
import com.nuvio.app.features.settings.SettingsBlockText
import com.nuvio.app.features.settings.SettingsSwitch
import com.nuvio.app.features.settings.settingsTextFieldColors
import kotlinx.serialization.json.*

@Composable
fun PluginSettingsDialog(
    scraperId: String,
    scraperName: String,
    layoutJson: String,
    onDismiss: () -> Unit
) {
    val json = remember { Json { ignoreUnknownKeys = true } }
    val layout = remember(layoutJson) {
        runCatching { json.parseToJsonElement(layoutJson).jsonArray }.getOrElse { JsonArray(emptyList()) }
    }

    val savedSettingsJson = remember(scraperId) { PluginStorage.loadScraperSettings(scraperId) ?: "{}" }
    val initialSettings = remember(savedSettingsJson) {
        runCatching { json.parseToJsonElement(savedSettingsJson).jsonObject }.getOrElse { JsonObject(emptyMap()) }
    }

    val currentSettings = remember { mutableStateMapOf<String, JsonElement>().apply { putAll(initialSettings) } }

    DialogSurface(onDismissRequest = onDismiss, title = "$scraperName Settings") {
        DialogOptions {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                layout.forEach { element ->
                    val field = element.jsonObject
                    val type = field["type"]?.jsonPrimitive?.content ?: "info"
                    val key = field["key"]?.jsonPrimitive?.content ?: ""
                    val label = field["label"]?.jsonPrimitive?.content ?: ""
                    val description = field["description"]?.jsonPrimitive?.content

                    when (type) {
                        "header" -> {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.nuvio.colors.textPrimary,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        "info" -> SettingsBlockText(null, label)
                        "text" -> {
                            val value = currentSettings[key]?.jsonPrimitive?.content ?: ""
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SettingsBlockText(label, description)
                                OutlinedTextField(
                                    value = value,
                                    onValueChange = { currentSettings[key] = JsonPrimitive(it) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    placeholder = { Text(field["placeholder"]?.jsonPrimitive?.content ?: "") },
                                    colors = settingsTextFieldColors(),
                                )
                            }
                        }
                        "select" -> {
                            val options = field["options"]?.jsonArray ?: JsonArray(emptyList())
                            val defaultValue = field["defaultValue"]?.jsonPrimitive?.content ?: ""
                            val currentValue = currentSettings[key]?.jsonPrimitive?.content ?: defaultValue

                            var expanded by remember { mutableStateOf(false) }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SettingsBlockText(label, description)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.nuvio.shapes.compactCard)
                                        .background(openPageFrosted)
                                        .clickable(role = Role.Button) { expanded = true }
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val selectedLabel = options.find {
                                        it.jsonObject["value"]?.jsonPrimitive?.content == currentValue
                                    }?.jsonObject?.get("label")?.jsonPrimitive?.content ?: currentValue

                                    Text(text = selectedLabel.ifBlank { "Select option" }, modifier = Modifier.weight(1f))
                                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                                }
                            }
                            if (expanded) {
                                DialogSurface(onDismissRequest = { expanded = false }, title = label) {
                                    DialogOptions {
                                        options.forEach { optionElement ->
                                            val option = optionElement.jsonObject
                                            val optionValue = option["value"]?.jsonPrimitive?.content ?: ""
                                            DialogOption(
                                                text = option["label"]?.jsonPrimitive?.content ?: "",
                                                selected = optionValue == currentValue,
                                                onClick = {
                                                    currentSettings[key] = JsonPrimitive(optionValue)
                                                    expanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        "toggle" -> {
                            val value = currentSettings[key]?.jsonPrimitive?.boolean ?: field["defaultValue"]?.jsonPrimitive?.boolean ?: false
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Box(modifier = Modifier.weight(1f)) { SettingsBlockText(label, description) }
                                SettingsSwitch(
                                    checked = value,
                                    onCheckedChange = { currentSettings[key] = JsonPrimitive(it) }
                                )
                            }
                        }
                    }
                }
            }
        }
        DialogButtons {
            DialogButton(text = "Cancel", onClick = onDismiss)
            DialogButton(
                text = "Save",
                onClick = {
                    val result = JsonObject(currentSettings.toMap())
                    PluginStorage.saveScraperSettings(scraperId, result.toString())
                    onDismiss()
                },
                style = DialogButtonStyle.Primary,
            )
        }
    }
}
