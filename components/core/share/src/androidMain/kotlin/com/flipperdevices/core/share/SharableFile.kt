package com.flipperdevices.core.share

import android.content.Context
import java.io.File

private const val SHARE_DIR = "sharedkeys/"

class SharableFile(
    context: Context,
    nameFile: String
) : File(
    File(context.cacheDir, SHARE_DIR),
    File(nameFile).name.takeUnless { it.isEmpty() || it == "." || it == ".." } ?: "file"
)
