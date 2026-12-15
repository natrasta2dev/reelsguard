package fr.codapps.reelsguard

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/**
 * Tuile des réglages rapides « Focus » : un appui bloque les vidéos courtes pendant 25 min
 * (50 min au deuxième appui). En mode strict, une session ne peut pas être arrêtée avant la fin.
 */
class FocusTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        val s = Schedule(this)
        val left = s.focusLeftMs()
        when {
            left <= 0 -> s.startFocus(FIRST_MIN)
            left <= FIRST_MIN * 60_000L && !s.isLocked() -> s.startFocus(SECOND_MIN)
            s.isLocked() -> Toast.makeText(this, tr("Mode strict : le Focus va jusqu'au bout", "Strict mode: Focus runs to the end"), Toast.LENGTH_SHORT).show()
            else -> s.stopFocus()
        }
        RemainingWidget.update(this)
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val s = Schedule(this)
        val left = s.focusLeftMs()
        tile.state = if (left > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Focus"
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            tile.subtitle = if (left > 0) tr("encore ${left / 60_000 + 1} min", "${left / 60_000 + 1} min left") else tr("$FIRST_MIN min", "$FIRST_MIN min")
        }
        tile.updateTile()
    }

    companion object {
        const val FIRST_MIN = 25
        const val SECOND_MIN = 50
    }
}
