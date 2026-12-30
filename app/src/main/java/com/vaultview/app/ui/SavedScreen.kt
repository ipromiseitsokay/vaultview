package com.vaultview.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.vaultview.app.data.Favorites
import com.vaultview.app.data.Game

@Composable
fun SavedScreen(onGame: (Game) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Saved", Favorites.items.size.takeIf { it > 0 }?.let { "$it" })
        if (Favorites.items.isEmpty()) CenterMessage("Press Save on any game to keep it here for later.")
        else GameGrid(Favorites.items.toList(), onGame, showSystem = true)
    }
}
