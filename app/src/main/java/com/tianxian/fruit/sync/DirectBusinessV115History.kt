package com.tianxian.fruit.sync

import java.time.LocalDate

/** No historical recalculation from today's grants. A synchronized local snapshot
 * is read-only and is explicitly labelled; it is never a payment admission. */
internal object DirectBusinessV115History {
    enum class Route { CURRENT_DIRECT, HISTORICAL_DIRECT, HISTORICAL_CACHE, BLOCK }
    fun route(preferences:DirectBusinessV115.Preferences,selected:String,operating:String):Route {
        require(LocalDate.parse(selected).toString()==selected && LocalDate.parse(operating).toString()==operating)
        if(selected>operating)return Route.BLOCK
        return when(preferences.mode) {
            DirectBusinessV115.Mode.UNKNOWN -> Route.BLOCK
            DirectBusinessV115.Mode.LEGACY -> if(selected<operating) Route.HISTORICAL_CACHE else Route.BLOCK
            DirectBusinessV115.Mode.DIRECT -> {
                val start=requireNotNull(preferences.effectiveDay)
                if(selected<start) Route.HISTORICAL_CACHE else if(selected<operating) Route.HISTORICAL_DIRECT else Route.CURRENT_DIRECT
            }
        }
    }
}
