// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Lightweight inline Material vector icons outside `material-icons-core`. */
object OmegaIcons {
    val Desktop: ImageVector by lazy {
        vectorIcon("Desktop") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(21f, 2f)
                horizontalLineTo(3f)
                curveTo(1.9f, 2f, 1f, 2.9f, 1f, 4f)
                verticalLineTo(16f)
                curveTo(1f, 17.1f, 1.9f, 18f, 3f, 18f)
                horizontalLineTo(10f)
                verticalLineTo(20f)
                horizontalLineTo(8f)
                verticalLineTo(22f)
                horizontalLineTo(16f)
                verticalLineTo(20f)
                horizontalLineTo(14f)
                verticalLineTo(18f)
                horizontalLineTo(21f)
                curveTo(22.1f, 18f, 23f, 17.1f, 23f, 16f)
                verticalLineTo(4f)
                curveTo(23f, 2.9f, 22.1f, 2f, 21f, 2f)
                close()
                moveTo(21f, 16f)
                horizontalLineTo(3f)
                verticalLineTo(4f)
                horizontalLineTo(21f)
                verticalLineTo(16f)
                close()
            }
        }
    }

    val Terminal: ImageVector by lazy {
        vectorIcon("Terminal") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(20f, 4f)
                horizontalLineTo(4f)
                curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f)
                verticalLineTo(18f)
                curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
                horizontalLineTo(20f)
                curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
                verticalLineTo(6f)
                curveTo(22f, 4.9f, 21.1f, 4f, 20f, 4f)
                close()
                moveTo(20f, 18f)
                horizontalLineTo(4f)
                verticalLineTo(8f)
                horizontalLineTo(20f)
                verticalLineTo(18f)
                close()
                moveTo(6f, 17f)
                lineTo(10f, 13f)
                lineTo(6f, 9f)
                lineTo(7.4f, 7.6f)
                lineTo(12.8f, 13f)
                lineTo(7.4f, 18.4f)
                lineTo(6f, 17f)
                close()
                moveTo(13f, 17f)
                horizontalLineTo(18f)
                verticalLineTo(15f)
                horizontalLineTo(13f)
                verticalLineTo(17f)
                close()
            }
        }
    }

    val Apps: ImageVector by lazy {
        vectorIcon("Apps") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(4f, 8f); horizontalLineTo(8f); verticalLineTo(4f); horizontalLineTo(4f); verticalLineTo(8f); close()
                moveTo(10f, 20f); horizontalLineTo(14f); verticalLineTo(16f); horizontalLineTo(10f); verticalLineTo(20f); close()
                moveTo(4f, 20f); horizontalLineTo(8f); verticalLineTo(16f); horizontalLineTo(4f); verticalLineTo(20f); close()
                moveTo(4f, 14f); horizontalLineTo(8f); verticalLineTo(10f); horizontalLineTo(4f); verticalLineTo(14f); close()
                moveTo(10f, 14f); horizontalLineTo(14f); verticalLineTo(10f); horizontalLineTo(10f); verticalLineTo(14f); close()
                moveTo(16f, 4f); verticalLineTo(8f); horizontalLineTo(20f); verticalLineTo(4f); horizontalLineTo(16f); close()
                moveTo(10f, 8f); horizontalLineTo(14f); verticalLineTo(4f); horizontalLineTo(10f); verticalLineTo(8f); close()
                moveTo(16f, 14f); horizontalLineTo(20f); verticalLineTo(10f); horizontalLineTo(16f); verticalLineTo(14f); close()
                moveTo(16f, 20f); horizontalLineTo(20f); verticalLineTo(16f); horizontalLineTo(16f); verticalLineTo(20f); close()
            }
        }
    }

    val Palette: ImageVector by lazy {
        vectorIcon("Palette") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2f)
                curveTo(6.49f, 2f, 2f, 6.49f, 2f, 12f)
                curveTo(2f, 17.51f, 6.49f, 22f, 12f, 22f)
                curveTo(13.38f, 22f, 14.5f, 20.88f, 14.5f, 19.5f)
                curveTo(14.5f, 18.89f, 14.27f, 18.33f, 13.89f, 17.89f)
                curveTo(13.53f, 17.47f, 13.3f, 16.92f, 13.3f, 16.32f)
                curveTo(13.3f, 14.94f, 14.42f, 13.82f, 15.8f, 13.82f)
                horizontalLineTo(17.5f)
                curveTo(19.98f, 13.82f, 22f, 11.8f, 22f, 9.32f)
                curveTo(22f, 5.26f, 17.52f, 2f, 12f, 2f)
                close()
            }
        }
    }

    val Chip: ImageVector by lazy {
        vectorIcon("Chip") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(9f, 2f); verticalLineTo(4f); horizontalLineTo(11f); verticalLineTo(2f); horizontalLineTo(9f); close()
                moveTo(13f, 2f); verticalLineTo(4f); horizontalLineTo(15f); verticalLineTo(2f); horizontalLineTo(13f); close()
                moveTo(9f, 20f); verticalLineTo(22f); horizontalLineTo(11f); verticalLineTo(20f); horizontalLineTo(9f); close()
                moveTo(13f, 20f); verticalLineTo(22f); horizontalLineTo(15f); verticalLineTo(20f); horizontalLineTo(13f); close()
                moveTo(2f, 9f); horizontalLineTo(4f); verticalLineTo(11f); horizontalLineTo(2f); verticalLineTo(9f); close()
                moveTo(2f, 13f); horizontalLineTo(4f); verticalLineTo(15f); horizontalLineTo(2f); verticalLineTo(13f); close()
                moveTo(20f, 9f); horizontalLineTo(22f); verticalLineTo(11f); horizontalLineTo(20f); verticalLineTo(9f); close()
                moveTo(20f, 13f); horizontalLineTo(22f); verticalLineTo(15f); horizontalLineTo(20f); verticalLineTo(13f); close()
                moveTo(6f, 6f); horizontalLineTo(18f); verticalLineTo(18f); horizontalLineTo(6f); verticalLineTo(6f); close()
                moveTo(8f, 8f); verticalLineTo(16f); horizontalLineTo(16f); verticalLineTo(8f); horizontalLineTo(8f); close()
            }
        }
    }

    private fun vectorIcon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()
}
