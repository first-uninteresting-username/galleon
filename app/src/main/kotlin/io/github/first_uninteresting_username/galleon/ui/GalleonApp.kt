package io.github.first_uninteresting_username.galleon.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import io.github.first_uninteresting_username.galleon.R
import io.github.first_uninteresting_username.galleon.navigation.Albums
import io.github.first_uninteresting_username.galleon.navigation.Photos
import io.github.first_uninteresting_username.galleon.navigation.Settings
import io.github.first_uninteresting_username.galleon.navigation.rememberNavigator

private data class TopLevelItem(
    val destination: NavKey,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
)

private val topLevelItems = listOf(
    TopLevelItem(Photos, R.string.photos, R.drawable.ic_photos),
    TopLevelItem(Albums, R.string.albums, R.drawable.ic_albums),
)

@Composable
fun GalleonApp() {
    val navigator = rememberNavigator(
        start = Photos,
        topLevels = topLevelItems.map(TopLevelItem::destination),
    )

    NavigationSuiteScaffold(
        navigationItems = {
            topLevelItems.forEach { item ->
                NavigationSuiteItem(
                    selected = navigator.topLevel == item.destination,
                    onClick = { navigator.selectTopLevel(item.destination) },
                    icon = { Icon(painterResource(item.icon), contentDescription = null) },
                    label = { Text(stringResource(item.label)) },
                )
            }
        },
    ) {
        NavDisplay(
            entries = navigator.entries(
                entryProvider {
                    entry<Photos> {
                        PlaceholderScreen(
                            title = stringResource(R.string.photos),
                            message = stringResource(R.string.photos_placeholder),
                            onOpenSettings = { navigator.open(Settings) },
                        )
                    }
                    entry<Albums> {
                        PlaceholderScreen(
                            title = stringResource(R.string.albums),
                            message = stringResource(R.string.albums_placeholder),
                            onOpenSettings = { navigator.open(Settings) },
                        )
                    }
                    entry<Settings> {
                        PlaceholderScreen(
                            title = stringResource(R.string.settings),
                            message = stringResource(R.string.settings_placeholder),
                            onBack = navigator::back,
                        )
                    }
                },
            ),
            onBack = navigator::back,
        )
    }
}
