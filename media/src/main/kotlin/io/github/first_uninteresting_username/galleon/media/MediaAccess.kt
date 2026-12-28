package io.github.first_uninteresting_username.galleon.media

import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build

/** What the user lets Galleon see. */
enum class MediaAccess {
    None,

    /** Only the photos and videos that the user picked, or only one of the two kinds. */
    Partial,

    /** Everything, as far as an app can tell. GrapheneOS Storage Scopes also looks like this. */
    Full,
    ;

    companion object {
        /** The permissions to request, both the first time and to change a partial selection. */
        val permissions: Array<String> = buildList {
            add(READ_MEDIA_IMAGES)
            add(READ_MEDIA_VIDEO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                add(READ_MEDIA_VISUAL_USER_SELECTED)
            }
        }.toTypedArray()

        fun current(context: Context): MediaAccess {
            val granted = permissions.filter {
                context.checkSelfPermission(it) == PERMISSION_GRANTED
            }
            return when {
                READ_MEDIA_IMAGES in granted && READ_MEDIA_VIDEO in granted -> Full
                granted.isNotEmpty() -> Partial
                else -> None
            }
        }
    }
}
