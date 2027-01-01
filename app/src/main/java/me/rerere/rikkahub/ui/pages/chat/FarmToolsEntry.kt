package me.rerere.rikkahub.ui.pages.chat

import android.content.Context
import android.content.Intent
import com.ramagro.ai.FarmToolsActivity
import com.ramagro.ai.FarmHostSetup
import com.ramagro.ai.FarmEntry
import me.rerere.rikkahub.ui.activity.FarmWeatherHostActivity

/** A fresh farm session never inherits chat/Weather coordinates or automatically queries any location service. */
internal fun farmToolsLaunchIntent(context: Context, entry: FarmEntry = FarmEntry.Tools): Intent =
    if (entry == FarmEntry.RainIrrigation)
        Intent(context, FarmWeatherHostActivity::class.java).putExtra(FarmWeatherHostActivity.EXTRA_IRRIGATION, true)
    else Intent(context, FarmToolsActivity::class.java).putExtra(FarmEntry.EXTRA, entry.name)
        .putExtra(FarmHostSetup.EMBEDDED_EXTRA, true)

internal fun openFarmTools(context: Context, entry: FarmEntry = FarmEntry.Tools) {
    context.startActivity(farmToolsLaunchIntent(context, entry))
}
