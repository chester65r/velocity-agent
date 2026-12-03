package com.velocity.agent.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.velocity.agent.core.SecureSettings
import com.velocity.agent.core.VaultGuardrail
import com.velocity.agent.data.*
import com.velocity.agent.service.VelocityAccessibilityService
import com.velocity.agent.service.VelocityNotificationListener
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sharedText = if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } else null

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                VelocityAgentApp(initialSharedText = sharedText)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VelocityAgentApp(initialSharedText: String?) {
    val context = LocalContext.current
    val db = remember { AppDatabase.getInstance(context) }
    val dao = remember { db.velocityDao() }
    val settings = remember { SecureSettings(context) }
    val foundry = remember { FoundryClient(settings) }
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    val opportunities by dao.observeOpportunities().collectAsState(initial = emptyList())
    val blacklist by dao.observeBlacklist().collectAsState(initial = emptyList())
    val registry by dao.observeRegistry().collectAsState(initial = emptyList())

    // Seed initial exclusions & registry on first launch
    LaunchedEffect(Unit) {
        VaultGuardrail.DEFAULT_HARD_EXCLUSIONS.forEach {
            dao.insertBlacklist(BlacklistEntity(it, it.uppercase(), "Permanent Hard Exclusion"))
        }
        listOf("Alomar", "Nuclei", "Fresha", "DHL", "Taj HR").forEach {
            dao.insertRegistry(RegistryEntity(it.lowercase(), it, "Prior Round", "SUBMITTED_LOCKED"))
        }
        if (!initialSharedText.isNullOrBlank()) {
            ingestOpportunity(initialSharedText, "", dao, foundry, settings)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Velocity Execution Agent", fontWeight = FontWeight.Bold) }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Bolt, contentDescription = "Radar") },
                    label = { Text("Radar") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.CheckCircle, contentDescription = "Approve") },
                    label = { Text("Approve (${opportunities.count { it.status == "READY_FOR_APPROVAL" }})") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Shield, contentDescription = "Vault") },
                    label = { Text("Vault & Rules") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> RadarScreen(
                    opportunities = opportunities,
                    onIngest = { text, url ->
                        scope.launch { ingestOpportunity(text, url, dao, foundry, settings) }
                    }
                )
                1 -> ApprovalAndHandoffScreen(
                    opportunities = opportunities,
                    onApprove = { item ->
                        scope.launch {
                            VelocityAccessibilityService.activeApprovedPayload = mapOf(
                                "name" to VaultGuardrail.LOCKED_NAME_EN,
                                "phone" to VaultGuardrail.LOCKED_PHONE,
                                "city" to VaultGuardrail.WORK_CITY
                            )
                            dao.updateOpportunity(item.copy(status = "SUBMITTED_UNVERIFIED"))
                            dao.insertRegistry(
                                RegistryEntity(item.entityName.lowercase(), item.entityName, item.channel, "SUBMITTED_UNVERIFIED")
                            )
                            if (item.url.startsWith("http")) {
                                CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(item.url))
                            }
                        }
                    },
                    onBlacklist = { item ->
                        scope.launch {
                            dao.insertBlacklist(BlacklistEntity(item.entityName.lowercase(), item.entityName, "Blacklisted from Approval Card"))
                            dao.updateOpportunity(item.copy(status = "BLOCKED", blockReason = "Blacklisted by owner"))
                        }
                    },
                    onToggleProof = { updated ->
                        scope.launch {
                            val allThree = updated.proofPage && updated.proofPortalList && updated.proofEmail
                            dao.updateOpportunity(
                                updated.copy(status = if (allThree) "VERIFIED" else "SUBMITTED_UNVERIFIED")
                            )
                        }
                    }
                )
                2 -> VaultAndRegistryScreen(
                    settings = settings,
                    blacklist = blacklist,
                    registry = registry,
                    onAddBlacklist = { name ->
                        scope.launch {
                            dao.insertBlacklist(BlacklistEntity(name.trim().lowercase(), name.trim(), "Manual block"))
                        }
                    }
                )
            }
        }
    }
}

private suspend fun ingestOpportunity(
    rawText: String,
    url: String,
    dao: VelocityDao,
    foundry: FoundryClient,
    settings: SecureSettings
) {
    val parsed = foundry.analyzeAndDraft(rawText, url)
    val entity = parsed.optString("entityName", "Unknown Entity")
    val summary = parsed.optString("summary", rawText.take(100))
    val channel = parsed.optString("channel", "Web")
    val minSal = if (parsed.has("postedMinSalary") && !parsed.isNull("postedMinSalary")) parsed.optInt("postedMinSalary") else null
    val maxSal = if (parsed.has("postedMaxSalary") && !parsed.isNull("postedMaxSalary")) parsed.optInt("postedMaxSalary") else null
    val answersObj = parsed.optJSONObject("answers") ?: JSONObject()

    val blacklistSet = dao.getAllBlacklistedNames().toSet()
    val registrySet = dao.getAllRegistryNames().toSet()

    val entityCheck = VaultGuardrail.checkEntityAllowed(entity, blacklistSet, registrySet)
    val gateCheck = VaultGuardrail.checkOpportunityGates(summary, rawText)
    val (currSal, expSal) = VaultGuardrail.computeCompensation(minSal, maxSal, settings.defaultSalaryBand)

    val status = when {
        !entityCheck.isAllowed -> "BLOCKED"
        !gateCheck.isAllowed -> "BLOCKED"
        answersObj.toString().contains("NEEDS_OWNER") -> "OWNER_ACTION_NEEDED"
        else -> "READY_FOR_APPROVAL"
    }
    val reason = entityCheck.blockReason ?: gateCheck.blockReason

    dao.insertOpportunity(
        OpportunityEntity(
            entityName = entity,
            summary = summary,
            channel = channel,
            url = url,
            status = status,
            blockReason = reason,
            attachedFile = VaultGuardrail.DEFAULT_FILE,
            currentSalary = currSal,
            expectedSalary = expSal,
            proposedAnswersJson = answersObj.toString()
        )
    )
}

@Composable
fun RadarScreen(
    opportunities: List<OpportunityEntity>,
    onIngest: (String, String) -> Unit
) {
    var inputUrl by remember { mutableStateOf("") }
    var inputText by remember { mutableStateOf("") }
    var isParsing by remember { mutableStateOf(false) }

    val verifiedCount = opportunities.count { it.status == "VERIFIED" }
    val readyCount = opportunities.count { it.status == "READY_FOR_APPROVAL" }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ElevatedCard(Modifier.weight(1f)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Ready Cards", style = MaterialTheme.typography.labelMedium)
                        Text("$readyCount", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    }
                }
                ElevatedCard(Modifier.weight(1f)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("3-Point Verified", style = MaterialTheme.typography.labelMedium)
                        Text("$verifiedCount", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Quick Radar Intake (or Share Link from any App)", fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = inputUrl,
                        onValueChange = { inputUrl = it },
                        label = { Text("Direct Portal URL") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        label = { Text("Paste Posting Details / Questions") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    Button(
                        onClick = {
                            if (inputText.isNotBlank() || inputUrl.isNotBlank()) {
                                isParsing = true
                                onIngest(inputText, inputUrl)
                                inputText = ""
                                inputUrl = ""
                                isParsing = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isParsing) "Checking Guardrails & Foundry..." else "Run Guardrails & Prepare Card")
                    }
                }
            }
        }

        items(opportunities) { item ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(item.entityName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        AssistChip(onClick = {}, label = { Text(item.status) })
                    }
                    Text(item.summary, style = MaterialTheme.typography.bodySmall)
                    if (item.blockReason != null) {
                        Text(item.blockReason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun ApprovalAndHandoffScreen(
    opportunities: List<OpportunityEntity>,
    onApprove: (OpportunityEntity) -> Unit,
    onBlacklist: (OpportunityEntity) -> Unit,
    onToggleProof: (OpportunityEntity) -> Unit
) {
    val activeItems = opportunities.filter { it.status != "BLOCKED" }
    val wallAlert = VelocityAccessibilityService.lastDetectedWall
    val otpAlert = VelocityNotificationListener.latestOtpAlert

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (wallAlert != null || otpAlert != null) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Owner Action Queue", fontWeight = FontWeight.Bold)
                        wallAlert?.let { Text("• $it") }
                        otpAlert?.let { Text("• Latest Code: $it") }
                    }
                }
            }
        }

        items(activeItems) { item ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.entityName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Channel: ${item.channel} | File: ${item.attachedFile}")
                    Text("Identity: ${VaultGuardrail.LOCKED_NAME_EN} | ${VaultGuardrail.LOCKED_PHONE}")
                    Text("Location: Residence ${VaultGuardrail.RESIDENCE_CITY} / Work ${VaultGuardrail.WORK_CITY}")
                    Text("Salary Formula: Current ${item.currentSalary} SAR | Expected ${item.expectedSalary} SAR")

                    if (item.status == "READY_FOR_APPROVAL" || item.status == "OWNER_ACTION_NEEDED") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onApprove(item) }, modifier = Modifier.weight(1f)) {
                                Text("Approve & Open")
                            }
                            OutlinedButton(onClick = { onBlacklist(item) }, modifier = Modifier.weight(1f)) {
                                Text("Skip & Block")
                            }
                        }
                    } else {
                        Text("3-Point Verification Checklist:", fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = item.proofPage,
                                onCheckedChange = { onToggleProof(item.copy(proofPage = it)) }
                            )
                            Text("1. Confirmation Page")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = item.proofPortalList,
                                onCheckedChange = { onToggleProof(item.copy(proofPortalList = it)) }
                            )
                            Text("2. Portal Applied List")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = item.proofEmail,
                                onCheckedChange = { onToggleProof(item.copy(proofEmail = it)) }
                            )
                            Text("3. Confirmation Email")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun VaultAndRegistryScreen(
    settings: SecureSettings,
    blacklist: List<BlacklistEntity>,
    registry: List<RegistryEntity>,
    onAddBlacklist: (String) -> Unit
) {
    val context = LocalContext.current
    var endpoint by remember { mutableStateOf(settings.foundryEndpoint) }
    var apiKey by remember { mutableStateOf(settings.foundryApiKey) }
    var fastModel by remember { mutableStateOf(settings.fastModelDeployment) }
    var deepModel by remember { mutableStateOf(settings.deepModelDeployment) }
    var newBlockEntity by remember { mutableStateOf("") }
    var savedBanner by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Microsoft Foundry Connection", fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = endpoint,
                        onValueChange = { endpoint = it },
                        label = { Text("Azure OpenAI v1 Endpoint") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("Foundry API Key (Encrypted)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = fastModel,
                            onValueChange = { fastModel = it },
                            label = { Text("Fast Model") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = deepModel,
                            onValueChange = { deepModel = it },
                            label = { Text("Deep Model") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = {
                            settings.foundryEndpoint = endpoint
                            settings.foundryApiKey = apiKey
                            settings.fastModelDeployment = fastModel
                            settings.deepModelDeployment = deepModel
                            savedBanner = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (savedBanner) "Saved Securely!" else "Save Foundry Credentials")
                    }
                }
            }
        }

        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Android System Permissions", fontWeight = FontWeight.Bold)
                    Button(
                        onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("1. Enable Accessibility Form Helper")
                    }
                    Button(
                        onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("2. Enable OTP & Confirmation Listener")
                    }
                }
            }
        }

        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Locked Identity Vault (Immutable)", fontWeight = FontWeight.Bold)
                    Text("Name: ${VaultGuardrail.LOCKED_NAME_EN}")
                    Text("Single Phone: ${VaultGuardrail.LOCKED_PHONE}")
                    Text("Residence: ${VaultGuardrail.RESIDENCE_CITY} | Work: ${VaultGuardrail.WORK_CITY}")
                    Text("Default File: ${VaultGuardrail.DEFAULT_FILE}")
                }
            }
        }

        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Hard-Exclusion Blacklist (${blacklist.size})", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newBlockEntity,
                            onValueChange = { newBlockEntity = it },
                            label = { Text("Entity to Block Forever") },
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            if (newBlockEntity.isNotBlank()) {
                                onAddBlacklist(newBlockEntity)
                                newBlockEntity = ""
                            }
                        }) { Text("Block") }
                    }
                    Text(blacklist.joinToString(", ") { it.displayName }, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        item {
            Text("Cross-Channel Registry (${registry.size})", fontWeight = FontWeight.Bold)
        }
        items(registry) { reg ->
            Text("• ${reg.displayName} — ${reg.status} (${reg.channel})", style = MaterialTheme.typography.bodySmall)
        }
    }
}
