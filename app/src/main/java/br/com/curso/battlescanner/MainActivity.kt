package br.com.curso.battlescanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.random.Random

data class PokemonChallenge(
    val name: String,
    val pokeId: Int,
    val type: String,
    val hp: Int,
    val trainer: String,
    val spriteUrl: String =
        "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/other/official-artwork/$pokeId.png"
) {
    fun toQrPayload(): String {
        return "POKE_BATTLE|$name|$pokeId|$type|$hp|$trainer|$spriteUrl"
    }

    companion object {
        fun fromQrPayload(raw: String): PokemonChallenge? {
            if (!raw.startsWith("POKE_BATTLE")) return null

            val parts = raw.split("|")

            if (parts.size >= 7) {
                return PokemonChallenge(
                    name = parts[1],
                    pokeId = parts[2].toIntOrNull() ?: 25,
                    type = parts[3],
                    hp = parts[4].toIntOrNull() ?: 100,
                    trainer = parts[5],
                    spriteUrl = parts[6]
                )
            }

            return null
        }
    }
}

val POKEDEX_PRESETS = listOf(
    PokemonChallenge("Pikachu", 25, "ELÉTRICO", 100, "Ash"),
    PokemonChallenge("Charizard", 6, "FOGO", 140, "Leon"),
    PokemonChallenge("Blastoise", 9, "ÁGUA", 135, "Gary"),
    PokemonChallenge("Venusaur", 3, "PLANTA", 130, "Red"),
    PokemonChallenge("Gengar", 94, "FANTASMA", 115, "Morty"),
    PokemonChallenge("Mewtwo", 150, "PSÍQUICO", 180, "Giovanni"),
    PokemonChallenge("Lucario", 448, "LUTADOR", 125, "Cynthia"),
    PokemonChallenge("Garchomp", 445, "DRAGÃO", 150, "Cynthia"),
    PokemonChallenge("Eevee", 133, "NORMAL", 90, "Penny")
)

fun generateQrCodeBitmap(content: String, size: Int = 512): Bitmap {
    val bitMatrix = MultiFormatWriter().encode(
        content,
        BarcodeFormat.QR_CODE,
        size,
        size
    )
    val width = bitMatrix.width
    val height = bitMatrix.height
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        val offset = y * width
        for (x in 0 until width) {
            pixels[offset + x] = if (bitMatrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    }
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    return bitmap
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BattleScannerTheme {
                ScannerApp()
            }
        }
    }
}

@Composable
fun BattleScannerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF00E676),
            secondary = Color(0xFF00B0FF),
            tertiary = Color(0xFFFFD600),
            error = Color(0xFFFF1744),
            background = Color(0xFF0A0A0A),
            surface = Color(0xFF161616)
        ),
        content = content
    )
}

@Composable
fun ScannerApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var selectedTab by remember { mutableStateOf(0) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasCameraPermission = granted
        }
    )

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            launcher.launch(Manifest.permission.CAMERA)
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF121212),
                contentColor = Color.White
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Text(if (selectedTab == 0) "📷" else "🔎", fontSize = 20.sp) },
                    label = { Text("Scanner de Duelo", fontWeight = FontWeight.Bold) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF00E676),
                        selectedTextColor = Color(0xFF00E676),
                        indicatorColor = Color(0xFF00E676).copy(alpha = 0.2f),
                        unselectedTextColor = Color.Gray
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Text("🎒", fontSize = 20.sp) },
                    label = { Text("Gerar QR PokéAPI", fontWeight = FontWeight.Bold) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF00B0FF),
                        selectedTextColor = Color(0xFF00B0FF),
                        indicatorColor = Color(0xFF00B0FF).copy(alpha = 0.2f),
                        unselectedTextColor = Color.Gray
                    )
                )
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (selectedTab == 0) {
                if (hasCameraPermission) {
                    ScannerScreen()
                } else {
                    CameraPermissionDeniedScreen(
                        onRequestPermission = { launcher.launch(Manifest.permission.CAMERA) },
                        onOpenSettings = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)
                            )
                            context.startActivity(intent)
                        }
                    )
                }
            } else {
                QrGeneratorScreen()
            }
        }
    }
}

@Composable
fun QrGeneratorScreen() {
    var trainerName by remember { mutableStateOf("Treinador(a)") }
    var selectedPokemon by remember { mutableStateOf(POKEDEX_PRESETS[0]) }
    var customHp by remember { mutableStateOf(120f) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val scrollState = rememberScrollState()

    LaunchedEffect(selectedPokemon, trainerName, customHp) {
        val challenge = selectedPokemon.copy(
            trainer = trainerName.ifBlank { "Treinador" },
            hp = customHp.toInt()
        )
        qrBitmap = generateQrCodeBitmap(challenge.toQrPayload(), 600)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0A))
            .verticalScroll(scrollState)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "🎒 GERADOR DE DESAFIO POKÉAPI",
            fontSize = 18.sp,
            fontWeight = FontWeight.Black,
            color = Color(0xFF00B0FF),
            letterSpacing = 1.sp
        )
        Text(
            text = "Gere seu QR Code e mostre para seu colega escanear!",
            fontSize = 12.sp,
            color = Color.Gray,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = trainerName,
            onValueChange = { trainerName = it },
            label = { Text("Seu Nome de Treinador(a)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color(0xFF00B0FF),
                unfocusedBorderColor = Color(0xFF333333),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            shape = RoundedCornerShape(12.dp)
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Escolha seu Pokémon de Duelo:",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.align(Alignment.Start)
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(POKEDEX_PRESETS) { poke ->
                val isSelected = poke.name == selectedPokemon.name
                Card(
                    modifier = Modifier
                        .width(105.dp)
                        .clickable { selectedPokemon = poke }
                        .border(
                            2.dp,
                            if (isSelected) Color(0xFF00E676) else Color.Transparent,
                            RoundedCornerShape(14.dp)
                        ),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) Color(0xFF1E293B) else Color(0xFF161616)
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AsyncImage(
                            model = poke.spriteUrl,
                            contentDescription = poke.name,
                            modifier = Modifier
                                .size(60.dp)
                                .clip(CircleShape)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = poke.name,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = poke.type,
                            fontSize = 9.sp,
                            color = Color(0xFF00E676),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Poder / HP:", fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.Bold)
            Text("${customHp.toInt()} HP", fontSize = 14.sp, color = Color(0xFFFFD600), fontWeight = FontWeight.Black)
        }
        Slider(
            value = customHp,
            onValueChange = { customHp = it },
            valueRange = 50f..250f,
            steps = 20,
            colors = SliderDefaults.colors(
                thumbColor = Color(0xFF00B0FF),
                activeTrackColor = Color(0xFF00B0FF)
            )
        )

        Spacer(modifier = Modifier.height(16.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(20.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "DESAFIO DE ${trainerName.uppercase()}", fontSize = 14.sp, fontWeight = FontWeight.Black, color = Color.Black )
                Text( text = "Pokémon:${selectedPokemon.name} (${selectedPokemon.type} • ${customHp.toInt()} HP)",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF0288D1)
                )

                Spacer(modifier = Modifier.height(12.dp))

                qrBitmap?.let { bitmap ->
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "QR Code de Duelo Pokémon",
                        modifier = Modifier
                            .size(230.dp)
                            .padding(4.dp)
                    )
                } ?: CircularProgressIndicator()

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "📱 Aponte a câmera de outro celular aqui!",
                    fontSize = 11.sp,
                    color = Color.DarkGray,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun ScannerScreen() {
    var rawScanResult by remember { mutableStateOf("Aponte para o QR Code de um colega") }
    var activeChallenge by remember { mutableStateOf<PokemonChallenge?>(null) }
    var scanningPaused by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize()) {
        CameraPreview(
            onBarcodeDetected = { code ->
                if (!scanningPaused) {
                    rawScanResult = code
                    val challenge = PokemonChallenge.fromQrPayload(code)
                    if (challenge != null) {
                        activeChallenge = challenge
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (activeChallenge != null) {
            BattleArenaOverlay(
                enemy = activeChallenge!!,
                onFlee = {
                    activeChallenge = null
                    rawScanResult = "Aponte para um QR Code"
                    scanningPaused = true
                    coroutineScope.launch {
                        delay(2500)
                        scanningPaused = false
                    }
                }
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(50.dp)
                    .border(3.dp, Color(0xFF00E676), RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "🎯 MIRA ATIVA: BUSCANDO DUELO",
                    color = Color(0xFF00E676),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    letterSpacing = 1.sp
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "STATUS DO SCANNER",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.Gray,
                    letterSpacing = 1.5.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = rawScanResult,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun BattleArenaOverlay(
    enemy: PokemonChallenge,
    onFlee: () -> Unit
) {
    val context = LocalContext.current
    var enemyCurrentHp by remember { mutableStateOf(enemy.hp) }
    var myCurrentHp by remember { mutableStateOf(100) }
    var battleLog by remember { mutableStateOf("Batalha iniciada contra o Pokémon de ${enemy.trainer}!") }
    val myPokemon = remember { POKEDEX_PRESETS[0] }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.92f))
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E0A0F)),
                border = androidx.compose.foundation.BorderStroke(2.dp, Color(0xFFFF1744)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "⚔️ DUELO P2P: DESAFIO DE ${enemy.trainer.uppercase()}! ⚔️",
                        color = Color(0xFFFF1744),
                        fontWeight = FontWeight.Black,
                        fontSize = 14.sp
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1A1A)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = enemy.spriteUrl,
                        contentDescription = enemy.name,
                        modifier = Modifier.size(90.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = enemy.name,
                            fontWeight = FontWeight.Black,
                            fontSize = 20.sp,
                            color = Color(0xFFFF1744)
                        )
                        Text(
                            text = "Tipo: ${enemy.type} | Treinador: ${enemy.trainer}",
                            fontSize = 12.sp,
                            color = Color.LightGray
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "HP: $enemyCurrentHp / ${enemy.hp}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        LinearProgressIndicator(
                            progress = { (enemyCurrentHp.toFloat() / enemy.hp).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = if (enemyCurrentHp > enemy.hp * 0.3f) Color(0xFF00E676) else Color(0xFFFF1744),
                            trackColor = Color(0xFF333333)
                        )
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF141414)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = battleLog,
                    modifier = Modifier.padding(14.dp),
                    fontSize = 13.sp,
                    color = Color(0xFFFFD600),
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF122018)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = myPokemon.spriteUrl,
                        contentDescription = myPokemon.name,
                        modifier = Modifier.size(80.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Meu: ${myPokemon.name}", fontWeight = FontWeight.Black, fontSize = 18.sp, color = Color(0xFF00E676) )
                        Text( text = "HP:$myCurrentHp / 100",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                        )
                        LinearProgressIndicator(
                            progress = { (myCurrentHp.toFloat() / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = Color(0xFF00E676),
                            trackColor = Color(0xFF333333)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (enemyCurrentHp <= 0) {
                                Toast.makeText(context, "O Pokémon já foi derrotado!", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            val myDamage = Random.nextInt(25, 45)
                            val newEnemyHp = (enemyCurrentHp - myDamage).coerceAtLeast(0)
                            enemyCurrentHp = newEnemyHp

                            if (newEnemyHp <= 0) {
                                battleLog = "🏆 VITÓRIA! Você derrotou o ${enemy.name} de ${enemy.trainer}!"
                            } else {
                                val enemyDamage = Random.nextInt(15, 30)
                                myCurrentHp = (myCurrentHp - enemyDamage).coerceAtLeast(0)
                                battleLog = "⚡ Você causou $myDamage de dano! ${enemy.name} contra-atacou causando $enemyDamage de dano!"
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("⚡ ATACAR", color = Color.Black, fontWeight = FontWeight.Black)
                    }

                    Button(
                        onClick = {
                            val heal = Random.nextInt(15, 25)
                            myCurrentHp = (myCurrentHp + heal).coerceAtMost(100)
                            battleLog = "🛡️ Você usou Defesa e recuperou $heal de HP!"
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00B0FF)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("🛡️ DEFENDER", color = Color.Black, fontWeight = FontWeight.Black)
                    }
                }

                Button(
                    onClick = onFlee,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF1744)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("🏃 FUGIR DA BATALHA", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun CameraPermissionDeniedScreen(
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0A))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF181818)),
            shape = RoundedCornerShape(20.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(text = "📷", fontSize = 48.sp)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Permissão de Câmera Necessária",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF00E676),
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Para escanear QR Codes de batalha e duelar contra seus colegas de classe, o aplicativo precisa de acesso à câmera do smartphone.",
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )
                Spacer(modifier = Modifier.height(24.dp))

                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("CONCEDER PERMISSÃO", color = Color.Black, fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF00B0FF))
                ) {
                    Text("ABRIR CONFIGURAÇÕES DO APP")
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "💡 Dica: Se o diálogo do Android não abrir, toque em 'Abrir Configurações', marque 'Câmera' e volte. O app abrirá a câmera automaticamente!",
                    fontSize = 12.sp,
                    color = Color.Gray,
                    textAlign = TextAlign.Center,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
fun CameraPreview(
    onBarcodeDetected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val barcodeScanner = remember { BarcodeScanning.getClient() }

    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
            barcodeScanner.close()
        }
    }

    AndroidView(
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            }
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)

            cameraProviderFuture.addListener({
                try {
                    val cameraProvider: ProcessCameraProvider = cameraProviderFuture.get()

                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also {
                            it.setAnalyzer(cameraExecutor) { imageProxy ->
                                processImageProxy(barcodeScanner, imageProxy, onBarcodeDetected)
                            }
                        }

                    val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        cameraSelector,
                        preview,
                        imageAnalysis
                    )
                } catch (exc: Exception) {
                    Log.e("CameraPreview", "Falha ao vincular CameraX ao ciclo de vida", exc)
                }
            }, ContextCompat.getMainExecutor(ctx))

            previewView
        },
        modifier = modifier
    )
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun processImageProxy(
    barcodeScanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    imageProxy: ImageProxy,
    onBarcodeDetected: (String) -> Unit
) {
    val mediaImage = imageProxy.image
    if (mediaImage != null) {
        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        barcodeScanner.process(image)
            .addOnSuccessListener { barcodes ->
                for (barcode in barcodes) {
                    val rawValue = barcode.rawValue
                    if (!rawValue.isNullOrBlank()) {
                        onBarcodeDetected(rawValue)
                    }
                }
            }
            .addOnFailureListener { exc ->
                Log.e("QRAnalyzer", "Erro na análise de frame do ML Kit", exc)
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    } else {
        imageProxy.close()
    }
}