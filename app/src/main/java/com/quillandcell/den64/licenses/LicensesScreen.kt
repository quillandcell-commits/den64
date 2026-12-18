package com.quillandcell.den64.licenses

import com.quillandcell.den64.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri

/** In-app "Open Source Licenses": every component, its license, full text, and source links. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var openText by remember { mutableStateOf<Pair<String, String>?>(null) }

    BackHandler { if (openText != null) openText = null else onBack() }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(openText?.first ?: "Open source licenses") },
            navigationIcon = { IconButton(onClick = { if (openText != null) openText = null else onBack() }) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") } },
        )
    }) { padding ->
        val shown = openText
        if (shown != null) {
            Text(
                shown.second,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            )
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Card(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Source code", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "This app includes software licensed under the GNU GPL v2. You can get the " +
                                "complete corresponding source code, including our changes and build scripts, " +
                                "from the repository below at no charge.",
                        )
                        val version = remember {
                            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
                        }
                        TextButton(onClick = { openUrl(context, OpenSourceLicenses.SOURCE_REPOSITORY) }) {
                            Text(OpenSourceLicenses.SOURCE_REPOSITORY)
                        }
                        if (version != null) {
                            // Each release is tagged v<versionName>: the exact source of this build.
                            TextButton(onClick = { openUrl(context, OpenSourceLicenses.sourceForVersion(version)) }) {
                                Text("Source for this version (v$version)")
                            }
                        }
                    }
                }
            }
            items(OpenSourceLicenses.components) { c ->
                Card(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(c.name, style = MaterialTheme.typography.titleMedium)
                        Text(c.license, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(c.note, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { openUrl(context, c.url) }) { Text("Project page") }
                        TextButton(onClick = {
                            val text = context.assets.open(c.licenseAsset).bufferedReader().use { it.readText() }
                            openText = c.license to text
                        }) { Text("Read full license") }
                    }
                }
            }
        }
    }
}

/** No browser installed (some handhelds/TV boxes): don't crash, just do nothing. */
private fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
}
