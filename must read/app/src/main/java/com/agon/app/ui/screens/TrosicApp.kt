package com.agon.app.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.agon.app.R
import com.agon.app.data.MusicViewModel
import com.agon.app.data.Track
import com.agon.app.ui.theme.AgonAppTheme

val Heading = FontFamily(Font(R.font.outfit_700, FontWeight.Bold))
val Body = FontFamily(Font(R.font.manrope_400), Font(R.font.manrope_600, FontWeight.SemiBold), Font(R.font.manrope_700, FontWeight.Bold))
private val Lime = Color(0xFFB9F568)
private val Shape = RoundedCornerShape(20.dp)

@Composable
fun TrosicApp(vm: MusicViewModel = viewModel()) {
    val view = LocalView.current
    SideEffect {
        val activity = view.context as? android.app.Activity
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !vm.dark
                isAppearanceLightNavigationBars = !vm.dark
            }
        }
    }
    AgonAppTheme(darkTheme = vm.dark) {
        val typography = Typography(
            bodyLarge = MaterialTheme.typography.bodyLarge.copy(fontFamily = Body),
            bodyMedium = MaterialTheme.typography.bodyMedium.copy(fontFamily = Body),
            bodySmall = MaterialTheme.typography.bodySmall.copy(fontFamily = Body),
            labelLarge = MaterialTheme.typography.labelLarge.copy(fontFamily = Body),
            titleLarge = MaterialTheme.typography.titleLarge.copy(fontFamily = Heading)
        )
        MaterialTheme(typography = typography) {
            var tab by rememberSaveable { mutableIntStateOf(0) }
            var player by remember { mutableStateOf(false) }
            var info by remember { mutableStateOf(false) }
            BackHandler(enabled = tab != 0 && !player) { tab = 0 }
            val play: (Track) -> Unit = { vm.select(it); player = true }
            val discover: (String) -> Unit = { vm.search(it); tab = 1 }
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    Column(Modifier.background(MaterialTheme.colorScheme.background)) {
                        AnimatedVisibility(visible = vm.current != null) { vm.current?.let { MiniPlayer(it) { player = true } } }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = .35f))
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(72.dp), verticalAlignment = Alignment.CenterVertically) {
                            val labels = listOf("Home", "Search", "Library", "Settings")
                            val icons = listOf(Icons.Outlined.Home, Icons.Outlined.Search, Icons.Outlined.LibraryMusic, Icons.Outlined.Tune)
                            labels.forEachIndexed { index, label ->
                                Column(Modifier.weight(1f).fillMaxHeight().clickable { tab = index }.padding(top = 11.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(Modifier.width(48.dp).height(29.dp).clip(CircleShape).background(if (tab == index) MaterialTheme.colorScheme.primary.copy(alpha = .12f) else Color.Transparent), contentAlignment = Alignment.Center) {
                                        Icon(icons[index], label, tint = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(23.dp))
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(label, fontSize = 10.sp, fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Normal, color = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    when (tab) {
                        0 -> DiscoverScreen(vm, discover, play, { info = true })
                        1 -> SearchPage(vm, discover, play)
                        2 -> LibraryPage(vm, play, { tab = 1 })
                        3 -> SettingsPage(vm) { info = true }
                    }
                }
            }
            if (player && vm.current != null) PlayerSheet(vm, onClose = { player = false })
            if (info) AlertDialog(onDismissRequest = { info = false }, icon = { Icon(Icons.Outlined.Shield, null) }, title = { Text("Just music. No account.", fontFamily = Heading) }, text = { Text("Discovery uses an anonymous YouTube Music session. Favorites and listening history stay on this device.\n\nThis compatibility build plays through YouTube's official embedded player. It does not contain the Metrolist native-stream resolver, background audio, or downloads. Some videos may require opening YouTube.\n\nNo passwords. No Google account stored.", fontSize = 14.sp) }, confirmButton = { TextButton(onClick = { info = false }) { Text("Got it") } })
        }
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier, size: Int = 25) { Text(text, modifier, fontFamily = Heading, fontSize = size.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.4).sp) }
@Composable
private fun Eyebrow(text: String, color: Color = MaterialTheme.colorScheme.primary) { Text(text, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp, color = color) }
@Composable
private fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Title(title, Modifier.weight(1f), 21); if (action != null) TextButton(onClick = onAction, contentPadding = PaddingValues(start = 12.dp)) { Text(action, fontSize = 11.sp, fontWeight = FontWeight.Bold); Icon(Icons.Default.ArrowForward, null, Modifier.padding(start = 5.dp).size(14.dp)) } }
}

@Composable
private fun DiscoverScreen(vm: MusicViewModel, discover: (String) -> Unit, play: (Track) -> Unit, info: () -> Unit) {
    var category by rememberSaveable { mutableStateOf("For you") }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                EqualizerLogo()
                Text("trosic", Modifier.padding(start = 9.dp), fontFamily = Heading, fontSize = 30.sp, letterSpacing = (-1.2).sp)
                Spacer(Modifier.weight(1f))
                Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = info).padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(5.dp).background(Lime, CircleShape)); Text("GUEST MODE", Modifier.padding(start = 7.dp), fontSize = 8.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = info, modifier = Modifier.padding(start = 5.dp).size(34.dp)) { Icon(Icons.Outlined.PersonOutline, "About guest mode", Modifier.size(22.dp)) }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 22.dp)) {
                Text("YOUR EVERYDAY ESCAPE", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(5.dp))
                Title("Find your next favorite.", size = 29)
            }
        }
        item {
            Row(Modifier.padding(horizontal = 22.dp).fillMaxWidth().height(49.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .75f)).border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = .45f), RoundedCornerShape(14.dp)).clickable { discover("") }.padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Songs, artists, a feeling…", Modifier.padding(start = 11.dp).weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                Icon(Icons.Outlined.NorthEast, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Row(Modifier.padding(horizontal = 22.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                listOf("For you", "Moods", "Genres", "Discover").forEach { label ->
                    val selected = category == label
                    val scale by animateFloatAsState(if (selected) 1f else .97f, label = "category scale")
                    Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .6f)).border(1.dp, if (selected) Color.Transparent else MaterialTheme.colorScheme.outline.copy(alpha = .5f), CircleShape).clickable { category = label }.padding(horizontal = 19.dp, vertical = 10.dp)) {
                        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        item { HeroCard { discover(when (category) { "Genres" -> "indie soul"; "Moods" -> "feel good music"; "Discover" -> "psychedelic jazz"; else -> "Khruangbin" }) } }
        item {
            Row(Modifier.padding(horizontal = 25.dp).fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.VerifiedUser, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Text("No account needed", Modifier.padding(start = 7.dp), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("  ·  ", color = MaterialTheme.colorScheme.outline)
                Text("Your library stays yours", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Column {
                Box(Modifier.padding(horizontal = 22.dp)) { SectionHeader(if (category == "Genres") "A world of sound" else if (category == "Discover") "Take the scenic route" else "Made for this moment", "Explore") { discover(if (category == "Genres") "jazz" else "chill music") } }
                Spacer(Modifier.height(12.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(when (category) { "Genres" -> genreCards; "Moods" -> feelingCards; "Discover" -> discoveryCards; else -> moodCards }) { item -> MoodTile(item) { discover(item.query) } }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 22.dp)) {
                SectionHeader("A little discovery", "See all") { discover("Khruangbin") }
                Text("Fresh sounds. A good place to start.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                Spacer(Modifier.height(14.dp))
                when {
                    vm.homeLoading -> LoadingRows()
                    vm.homeError != null -> InlineError(vm.homeError!!, vm::loadHome)
                    vm.homeTracks.isEmpty() -> EmptyPanel(Icons.Outlined.MusicNote, "Something new is waiting", "Search for an artist to find your next favorite.")
                    else -> vm.homeTracks.take(4).forEach { TrackRow(it, vm.favorites.any { f -> f.id == it.id }, { play(it) }, { vm.favorite(it) }) }
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 22.dp).fillMaxWidth().clip(Shape).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f)).clickable(onClick = info).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Headphones, null, Modifier.size(25.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(start = 13.dp).weight(1f)) { Text("Less friction. More feeling.", fontFamily = Heading, fontSize = 16.sp); Text("Discover music without signing in.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
                Icon(Icons.Default.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EqualizerLogo() { Row(Modifier.size(25.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) { listOf(11, 23, 17, 9).forEach { h -> Box(Modifier.width(4.dp).height(h.dp).background(MaterialTheme.colorScheme.primary, CircleShape)) } } }

@Composable
private fun HeroCard(onClick: () -> Unit) {
    Box(Modifier.padding(horizontal = 22.dp).fillMaxWidth().height(252.dp).clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick)) {
        Image(painterResource(R.drawable.hero_aurora), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xEE101D16), Color(0x8814221C), Color(0x15101B13)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xC50D1712)))))
        Column(Modifier.fillMaxSize().padding(23.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(5.dp).background(Lime, CircleShape)); Text("MUSIC, UNFROZEN.", Modifier.padding(start = 7.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp, color = Lime) }
            Spacer(Modifier.height(18.dp))
            Text("All the music.\nNone of the login.", fontFamily = Heading, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 34.sp, letterSpacing = (-.6).sp, color = Color(0xFFF7FAF1))
            Spacer(Modifier.height(10.dp))
            Text("A world of sound. One less sign-in.", fontSize = 10.sp, color = Color(0xFFCBD3C5))
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Color(0xFF17200D)), contentPadding = PaddingValues(horizontal = 18.dp), modifier = Modifier.height(39.dp)) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Text("Start exploring", Modifier.padding(start = 5.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                Icon(Icons.Outlined.GraphicEq, null, Modifier.size(29.dp), tint = Lime.copy(alpha = .8f))
            }
        }
    }
}

private data class DiscoveryCard(val title: String, val subtitle: String, val query: String, val image: Int, val accent: Color)
private val moodCards = listOf(DiscoveryCard("After hours", "Let the night play out", "late night synthwave", R.drawable.after_hours, Color(0xFFEBB2DD)), DiscoveryCard("Slow mornings", "Ease into your day", "acoustic morning", R.drawable.slow_mornings, Color(0xFFD2EAB1)), DiscoveryCard("Deep focus", "Find your flow", "ambient focus", R.drawable.deep_focus, Color(0xFFEADAC0)))
private val genreCards = listOf(DiscoveryCard("Indie soul", "Off the beaten track", "indie soul", R.drawable.after_hours, Color(0xFFEBB2DD)), DiscoveryCard("Acoustic", "Back to the roots", "acoustic folk", R.drawable.slow_mornings, Color(0xFFD2EAB1)), DiscoveryCard("Electronic", "A different frequency", "electronic", R.drawable.deep_focus, Color(0xFFEADAC0)))

private val feelingCards = listOf(DiscoveryCard("Full energy", "Turn your day around", "feel good dance music", R.drawable.after_hours, Color(0xFFEBB2DD)), DiscoveryCard("A little calm", "Take a deeper breath", "peaceful piano", R.drawable.slow_mornings, Color(0xFFD2EAB1)), DiscoveryCard("In the zone", "Everything falls into place", "instrumental focus", R.drawable.deep_focus, Color(0xFFEADAC0)))
private val discoveryCards = listOf(DiscoveryCard("Night drive", "Follow a new direction", "synthwave night drive", R.drawable.after_hours, Color(0xFFEBB2DD)), DiscoveryCard("Wander more", "A soundtrack for the way", "indie folk discovery", R.drawable.slow_mornings, Color(0xFFD2EAB1)), DiscoveryCard("New horizons", "Jazz without the boundaries", "psychedelic jazz", R.drawable.deep_focus, Color(0xFFEADAC0)))

@Composable
private fun MoodTile(card: DiscoveryCard, onClick: () -> Unit) {
    Column(Modifier.width(146.dp).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(15.dp))) {
            Image(painterResource(card.image), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .7f)))))
            Icon(Icons.Outlined.NorthEast, null, Modifier.align(Alignment.TopEnd).padding(10.dp).size(16.dp), tint = Color.White)
            Text(card.title, Modifier.align(Alignment.BottomStart).padding(13.dp), fontFamily = Heading, fontSize = 22.sp, color = card.accent, lineHeight = 23.sp)
        }
        Text(card.subtitle, Modifier.padding(top = 9.dp), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TrackRow(track: Track, favorite: Boolean, onClick: () -> Unit, onFavorite: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(track, Modifier.size(49.dp))
        Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 12.sp); Text(track.artist.ifBlank { "YouTube Music" } + if (track.duration.isNotEmpty()) "  ·  ${track.duration}" else "", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 5.dp)) }
        IconButton(onClick = onFavorite) { Icon(if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, if (favorite) "Remove from favorites" else "Save to favorites", Modifier.size(19.dp), tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun Artwork(track: Track, modifier: Modifier = Modifier) { Box(modifier.clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); if (track.artwork.isNotEmpty()) AsyncImage(track.artwork, "${track.title} artwork", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }

@Composable
private fun SearchPage(vm: MusicViewModel, discover: (String) -> Unit, play: (Track) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val runSearch = { keyboard?.hide(); vm.search() }
    LazyColumn(contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { Eyebrow("A WORLD OF SOUND"); Spacer(Modifier.height(7.dp)); Title("What moves you?", size = 31) }
        item {
            OutlinedTextField(value = vm.query, onValueChange = { vm.query = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Songs, artists, a feeling…", fontSize = 13.sp) }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, trailingIcon = { if (vm.query.isNotEmpty()) IconButton(onClick = { vm.query = "" }) { Icon(Icons.Default.Close, "Clear query") } }, singleLine = true, shape = RoundedCornerShape(15.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { runSearch() }))
            Spacer(Modifier.height(10.dp)); Button(onClick = runSearch, enabled = vm.query.isNotBlank() && !vm.loading, modifier = Modifier.fillMaxWidth().height(45.dp)) { Text("Find music") }
        }
        if (vm.lastQuery.isEmpty()) {
            item { Title("Find your frequency", size = 22); Text("Pick a mood. See where it takes you.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }
            items(moodCards + genreCards) { card ->
                Row(Modifier.fillMaxWidth().height(90.dp).clip(Shape).background(MaterialTheme.colorScheme.surfaceVariant).clickable { discover(card.query) }, verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(card.image), null, Modifier.width(100.dp).fillMaxHeight(), contentScale = ContentScale.Crop)
                    Column(Modifier.weight(1f).padding(16.dp)) { Title(card.title, size = 20); Text(card.subtitle, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
                    Icon(Icons.Default.ArrowForward, null, Modifier.padding(end = 16.dp).size(20.dp))
                }
            }
        } else {
            item { SectionHeader("Results for “${vm.lastQuery}”"); Text("YouTube Music · anonymous discovery", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            when {
                vm.loading -> item { LoadingRows() }
                vm.error != null -> item { InlineError(vm.error!!) { vm.search() } }
                vm.results.isEmpty() -> item { EmptyPanel(Icons.Outlined.SearchOff, "No tracks found", "Try a different song title or artist.") }
                else -> items(vm.results, key = { it.id }) { track -> TrackRow(track, vm.favorites.any { it.id == track.id }, { play(track) }, { vm.favorite(track) }) }
            }
        }
    }
}

@Composable
private fun LibraryPage(vm: MusicViewModel, play: (Track) -> Unit, search: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(0) }
    val tracks = if (selected == 0) vm.favorites else vm.recent
    LazyColumn(contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { Eyebrow("KEPT CLOSE. STORED LOCAL."); Spacer(Modifier.height(7.dp)); Title("Your little universe.", size = 30) }
        item {
            Row(Modifier.fillMaxWidth().clip(Shape).background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = .20f), MaterialTheme.colorScheme.surfaceVariant))).padding(23.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Favorite, null, Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(start = 18.dp)) { Title("The ones you love", size = 22); Text("${vm.favorites.size} saved tracks · only on this device", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }
            }
        }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf("Favorites", "Recently opened").forEachIndexed { index, text -> FilterChip(selected = selected == index, onClick = { selected = index }, label = { Text(text, fontSize = 11.sp) }) } } }
        if (tracks.isEmpty()) item { EmptyPanel(if (selected == 0) Icons.Outlined.FavoriteBorder else Icons.Outlined.History, if (selected == 0) "Make room for favorites" else "Your next chapter starts here", if (selected == 0) "Tap the heart next to any song.\nNo account, no sync, just your music." else "Tracks you open will appear here."); Button(onClick = search, modifier = Modifier.fillMaxWidth()) { Text("Discover something good") } }
        else items(tracks, key = { it.id }) { track -> TrackRow(track, vm.favorites.any { it.id == track.id }, { play(track) }, { vm.favorite(track) }) }
    }
}

@Composable
private fun SettingsPage(vm: MusicViewModel, info: () -> Unit) {
    var clear by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var license by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item { Eyebrow("MAKE YOURSELF AT HOME"); Spacer(Modifier.height(7.dp)); Title("A little more you.", size = 31) }
        item { Row(Modifier.fillMaxWidth().clip(Shape).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = info).padding(20.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.VerifiedUser, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary); Column(Modifier.weight(1f).padding(start = 15.dp)) { Title("Listening as a guest", size = 21); Text("No account connected. That's the point.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 5.dp)) }; Icon(Icons.Default.ChevronRight, null) } }
        item {
            Eyebrow("YOUR EXPERIENCE", MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(12.dp))
            SettingsRow(Icons.Outlined.DarkMode, "After-dark appearance", "Easy on the eyes. Good for the mood.") { Switch(checked = vm.dark, onCheckedChange = vm::setAppearance) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = .3f))
            SettingsRow(Icons.Outlined.History, "Clear listening history", "Your favorites won't be touched.", { clear = true }) { Icon(Icons.Default.ChevronRight, null) }
        }
        item {
            Eyebrow("PRIVATE BY DESIGN", MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(12.dp))
            SettingsRow(Icons.Outlined.Shield, "How guest mode works", "Your music, without the sign-in.", info) { Icon(Icons.Default.ChevronRight, null) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = .3f))
            SettingsRow(Icons.Outlined.Refresh, "Reset discovery session", "Start a fresh anonymous session.", { reset = true }) { Icon(Icons.Default.ChevronRight, null) }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(Shape).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .6f)).padding(19.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.Info, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.primary); Text("About this build", Modifier.padding(start = 9.dp), fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                Text("Compatibility edition · 1.0\n\nLive anonymous discovery and device-local favorites. Playback uses the official YouTube embed, not Metrolist's native resolver. Background playback and downloads are not included. Availability and age restrictions are controlled by YouTube.", fontSize = 12.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
                TextButton(onClick = { license = true }, contentPadding = PaddingValues(top = 12.dp)) { Text("Open-source licenses", fontSize = 12.sp); Icon(Icons.Default.ArrowForward, null, Modifier.padding(start = 6.dp).size(15.dp)) }
            }
        }
        item { Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Text("trosic", fontFamily = Heading, fontSize = 26.sp, color = MaterialTheme.colorScheme.onSurfaceVariant); Text("MUSIC, UNFROZEN.", Modifier.padding(top = 5.dp), fontSize = 8.sp, letterSpacing = 2.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("A fresh start?") }, text = { Text("Remove recently opened tracks from this device? Your favorites will stay saved.") }, confirmButton = { TextButton(onClick = { vm.clearHistory(); clear = false }) { Text("Clear history") } }, dismissButton = { TextButton(onClick = { clear = false }) { Text("Keep it") } })
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("Reset anonymous session?") }, text = { Text("A new anonymous discovery identity will be requested. Your library will stay on this device.") }, confirmButton = { TextButton(onClick = { vm.resetSession(); reset = false }) { Text("Reset session") } }, dismissButton = { TextButton(onClick = { reset = false }) { Text("Cancel") } })
    if (license) LicenseDialog { license = false }
}

@Composable
private fun SettingsRow(icon: ImageVector, title: String, subtitle: String, click: (() -> Unit)? = null, end: @Composable () -> Unit) { Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(if (click != null) Modifier.clickable(onClick = click) else Modifier).padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Column(Modifier.padding(start = 14.dp).weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold, fontSize = 12.sp); Text(subtitle, modifier = Modifier.padding(top = 5.dp), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }; end() } }

@Composable
private fun EmptyPanel(icon: ImageVector, title: String, subtitle: String) { Column(Modifier.fillMaxWidth().padding(vertical = 35.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, null, Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary); Title(title, Modifier.padding(top = 18.dp), 21); Text(subtitle, Modifier.padding(top = 10.dp), fontSize = 12.sp, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
@Composable
private fun InlineError(message: String, retry: () -> Unit) { Column(Modifier.fillMaxWidth().clip(Shape).background(MaterialTheme.colorScheme.surfaceVariant).padding(20.dp)) { Icon(Icons.Outlined.WifiOff, null, tint = MaterialTheme.colorScheme.primary); Text(message, Modifier.padding(top = 12.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant); TextButton(onClick = retry) { Text("Try again"); Icon(Icons.Default.Refresh, null, Modifier.padding(start = 6.dp).size(15.dp)) } } }
@Composable
private fun LoadingRows() { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Text("Finding your frequency…", Modifier.padding(start = 12.dp), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }; repeat(3) { Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(48.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant)); Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Box(Modifier.width(160.dp).height(11.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)); Box(Modifier.width(95.dp).height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) } } } } }
@Composable
private fun MiniPlayer(track: Track, open: () -> Unit) { Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = open).padding(9.dp), verticalAlignment = Alignment.CenterVertically) { Artwork(track, Modifier.size(37.dp)); Column(Modifier.padding(horizontal = 12.dp).weight(1f)) { Text(track.title, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold); Text("Open player · ${track.artist}", fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp)) }; Icon(Icons.Default.PlayCircleFilled, "Open player", Modifier.size(33.dp), tint = MaterialTheme.colorScheme.primary) } }

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PlayerSheet(vm: MusicViewModel, onClose: () -> Unit) {
    val track = vm.current ?: return
    val context = LocalContext.current
    var web: WebView? by remember { mutableStateOf(null) }
    var ready by remember(track.id) { mutableStateOf(false) }
    var standardPlayer by remember(track.id) { mutableStateOf(false) }
    var pausePreviewSignal by remember(track.id) { mutableIntStateOf(0) }
    var playerError by remember(track.id) { mutableStateOf<String?>(null) }
    val appOrigin = "https://${context.packageName}"
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    fun useStandardPlayer() {
        pausePreviewSignal++
        standardPlayer = true
        ready = false
        playerError = null
        web?.apply {
            removeJavascriptInterface("TrosicPlayback")
            loadUrl("https://m.youtube.com/watch?v=${track.id}&hl=en")
        }
    }
    LaunchedEffect(track.id, standardPlayer) {
        kotlinx.coroutines.delay(20_000)
        if (!ready && playerError == null) playerError = "The player is taking too long to connect. Try the standard player or open YouTube."
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                web?.evaluateJavascript("""document.querySelector('iframe')?.contentWindow.postMessage('{"event":"command","func":"pauseVideo","args":[]}', 'https://www.youtube-nocookie.com');""", null)
                web?.onPause()
            } else if (event == Lifecycle.Event.ON_RESUME) web?.onResume()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(track.id) { onDispose { web?.apply { removeJavascriptInterface("TrosicPlayback"); stopLoading(); loadUrl("about:blank"); destroy() }; web = null } }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Eyebrow("NOW EXPLORING"); Spacer(Modifier.weight(1f)); IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowDown, "Close player") } }
            Title(track.title, size = 27); Text(track.artist, Modifier.padding(top = 7.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(20.dp))
            key(track.id) {
                com.agon.app.ui.components.AudioPreviewControl(track, pausePreviewSignal) {
                    web?.evaluateJavascript("""document.querySelector('iframe')?.contentWindow.postMessage('{"event":"command","func":"pauseVideo","args":[]}', 'https://www.youtube-nocookie.com');document.querySelectorAll('video,audio').forEach(function(media){media.pause();});""", null)
                }
            }
            Text("Full track · YouTube", Modifier.padding(top = 20.dp, bottom = 10.dp), fontSize = 13.sp)
            Box(Modifier.fillMaxWidth().aspectRatio(if (standardPlayer) 4f / 5f else 16f / 9f).clip(Shape).background(Color.Black), contentAlignment = Alignment.Center) {
                key(track.id) {
                    AndroidView(factory = { ctx -> WebView(ctx).apply {
                        web = this
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        webChromeClient = WebChromeClient()
                        // Only readiness/error signals cross this bridge; no credentials or native actions.
                        addJavascriptInterface(PlaybackEvents { event ->
                            mainHandler.post {
                                if (web !== this || standardPlayer) return@post
                                when (event) {
                                    "ready" -> { ready = true }
                                    "playing" -> { ready = true; playerError = null; pausePreviewSignal++ }
                                    "error:101", "error:150", "error:153", "error:5" -> {
                                        ready = true
                                        playerError = "YouTube refused embedded playback. A bot check or embedding restriction may apply. Try the separate audio preview above, or open YouTube for the full track."
                                    }
                                    "error:100" -> { ready = true; playerError = "This video was removed or is private. Choose another track." }
                                    "load-error" -> { ready = true; playerError = "Couldn't load the video player. Check your connection and try the standard player." }
                                    else -> if (event.startsWith("error:")) { ready = true; playerError = "YouTube couldn't play this track. Try the standard player." }
                                }
                            }
                        }, "TrosicPlayback")
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (standardPlayer) {
                                    ready = true
                                    view?.evaluateJavascript("""/(confirm you.re not a bot|sign in to confirm)/i.test(document.body?.innerText || '')""") { blocked ->
                                        if (blocked == "true") playerError = "YouTube is requiring a bot check in this environment. The in-app page cannot clear it. Use the audio preview above or open YouTube."
                                    }
                                }
                            }
                            override fun onReceivedError(view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
                                if (request?.isForMainFrame == true) {
                                    ready = true
                                    playerError = "Couldn't connect to the player. Check your connection and try again."
                                }
                            }
                            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return true
                                val host = uri.host.orEmpty()
                                return uri.scheme != "https" || host !in setOf("www.youtube.com", "m.youtube.com", "youtube.com", "www.youtube-nocookie.com")
                            }
                        }
                        // A real app identity is required: a fabricated youtube.com parent can
                        // cause missing-client/referrer failures (153) in an Android WebView.
                        val html = """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1.0"><meta name="referrer" content="strict-origin-when-cross-origin"><style>html,body,#player{margin:0;width:100%;height:100%;background:#000}iframe{width:100%;height:100%;border:0}</style></head><body><div id="player"></div><script>
                        function signal(value){if(window.TrosicPlayback){window.TrosicPlayback.onEvent(value);}}
                        window.onYouTubeIframeAPIReady=function(){
                          window.player=new YT.Player('player',{host:'https://www.youtube-nocookie.com',videoId:'${track.id}',playerVars:{playsinline:1,rel:0,autoplay:1,origin:'$appOrigin',widget_referrer:'$appOrigin/'},events:{
                            onReady:function(event){signal('ready');event.target.playVideo();},
                            onStateChange:function(event){if(event.data===1){signal('playing');}},
                            onError:function(event){signal('error:'+event.data);}
                          }});
                        };
                        var script=document.createElement('script');script.src='https://www.youtube.com/iframe_api';script.onerror=function(){signal('load-error');};document.head.appendChild(script);
                        </script></body></html>"""
                        loadDataWithBaseURL("$appOrigin/", html, "text/html", "utf-8", null)
                    } }, modifier = Modifier.fillMaxSize())
                }
                if (!ready && playerError == null) CircularProgressIndicator(color = Lime)
            }
            playerError?.let { message ->
                Text(message, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                TextButton(onClick = { useStandardPlayer() }) { Text(if (standardPlayer) "Retry player" else "Try standard player") }
            }
            Row(Modifier.padding(top = 17.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.Info, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Text(if (standardPlayer) "Standard YouTube player · tap video to play" else "Official YouTube player · tap video if playback hasn't started", Modifier.padding(start = 8.dp), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val favorite = vm.favorites.any { it.id == track.id }
                FilledTonalButton(onClick = { vm.favorite(track) }, modifier = Modifier.weight(1f)) { Icon(if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, null, Modifier.size(18.dp)); Text(if (favorite) "Saved" else "Save track", Modifier.padding(start = 7.dp), fontSize = 11.sp) }
                OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=${track.id}"))) }.onFailure { android.widget.Toast.makeText(context, "No app is available to open YouTube.", android.widget.Toast.LENGTH_LONG).show() } }, modifier = Modifier.weight(1f)) { Text("Open YouTube", fontSize = 11.sp); Icon(Icons.Outlined.OpenInNew, null, Modifier.padding(start = 7.dp).size(15.dp)) }
            }
            Text("Audio previews are short iTunes Store excerpts, not full songs. Full-track playback uses YouTube and may be blocked by its bot checks or account restrictions. This app does not bypass them.", Modifier.padding(top = 16.dp), fontSize = 10.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private class PlaybackEvents(private val callback: (String) -> Unit) {
    @android.webkit.JavascriptInterface
    fun onEvent(event: String) {
        if (event in setOf("ready", "playing", "load-error", "error:2", "error:5", "error:100", "error:101", "error:150", "error:153")) callback(event)
    }
}

@Composable
private fun LicenseDialog(close: () -> Unit) {
    val context = LocalContext.current
    var file by remember { mutableStateOf<String?>(null) }
    val text = remember(file) { file?.let { context.assets.open("licenses/$it").bufferedReader().use { it.readText() } } }
    AlertDialog(onDismissRequest = close, title = { Text(if (file == null) "Open-source acknowledgments" else "License text", fontFamily = Heading) }, text = {
        if (text != null) LazyColumn(Modifier.heightIn(max = 400.dp)) { item { Text(text, fontSize = 10.sp, lineHeight = 16.sp) } }
        else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Built using Trosic's public design assets. Metrolist and innertubex are research references only; their playback code is not linked in this compatibility APK.", fontSize = 12.sp)
            listOf("Trosic · GPL-3.0" to "TROSIC-GPL-3.0.txt", "Trosic notices" to "TROSIC-NOTICE.txt", "Manrope · Open Font License" to "MANROPE-OFL.txt", "Outfit · Open Font License" to "OUTFIT-OFL.txt").forEach { (label, path) -> Text(label, Modifier.clickable { file = path }.padding(vertical = 5.dp), color = MaterialTheme.colorScheme.primary, fontSize = 12.sp) }
            Text("Photography: Robert Pügner, Darkhanbaatar Baasanjav, Free Nature Stock, Steve Pancrate / Pexels.\n\nAndroidX · Apache-2.0\nCoil · Apache-2.0\nKotlin · Apache-2.0", fontSize = 10.sp, lineHeight = 17.sp)
        }
    }, confirmButton = { TextButton(onClick = { if (file == null) close() else file = null }) { Text(if (file == null) "Done" else "Back") } })
}
