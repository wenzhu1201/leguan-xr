package com.itemshop.app

import com.itemshop.app.content.ShopWindow
import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultStage {
            ShopWindow()
        }
    }
