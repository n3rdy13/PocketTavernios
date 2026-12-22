package com.pockettavern.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.pockettavern.app.AppContainer

val LocalApp = staticCompositionLocalOf<AppContainer> { error("No app") }

/** Pages of the app. The open chat is held by ChatController, so its route needs no arguments. */
object Route {
    const val MAIN = "main"
    const val CHAT = "chat"
    const val CREATE = "create"
    const val EDIT = "edit"
    const val CONNECTION = "connection"
    const val GENERATION = "generation"
    const val PERSONA = "persona"
    const val SPEECH = "speech"
    const val BACKUP = "backup"
    const val LOG = "log"
}

@Composable
fun App(app: AppContainer, nav: NavHostController = rememberNavController(), start: String = Route.MAIN) {
    androidx.compose.runtime.CompositionLocalProvider(LocalApp provides app) {
        PocketTavernTheme {
            Surface(Modifier.fillMaxSize(), color = PT.Background) {
                val back: () -> Unit = { nav.popBackStack() }
                NavHost(nav, startDestination = start) {
                    composable(Route.MAIN) { MainScreen(go = { nav.navigate(it) { launchSingleTop = true } }) }
                    composable(Route.CHAT) { ChatScreen(back, go = { nav.navigate(it) { launchSingleTop = true } }) }
                    composable(Route.CREATE) { EditCharacterScreen(null, back) }
                    composable(Route.EDIT) { EditCharacterScreen(app.chat.state.value.character?.avatar, back) }
                    composable(Route.CONNECTION) { ConnectionScreen(back) }
                    composable(Route.GENERATION) { GenerationScreen(back) }
                    composable(Route.PERSONA) { PersonaScreen(back) }
                    composable(Route.SPEECH) { SpeechScreen(back) }
                    composable(Route.BACKUP) { BackupScreen(back) }
                    composable(Route.LOG) { LogScreen(back) }
                }
            }
        }
    }
}
