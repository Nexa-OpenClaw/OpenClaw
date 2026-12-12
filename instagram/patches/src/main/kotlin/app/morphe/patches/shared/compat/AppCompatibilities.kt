package app.morphe.patches.shared.compat

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.SupportedAbi

internal object AppCompatibilities {
    private const val INSTAGRAM_COLOR = 0xE1306C
    const val INSTAGRAM_PACKAGE = "com.instagram.android"
    const val INSTAGRAM_SIGNER_SHA256 = "5f3e50f435583c9ae626302a71f7340044087a7e2c60adacfc254205a993e305"
    const val META_ROTATED_SIGNER_SHA256 = "3a10c50c18ba937506c2875e9047be74f8fd8b86fae2ff9feaa50a81fcb4c014"
    const val INSTAGRAM_TARGET_VERSION = "457.0.0.55.73"
    const val INSTAGRAM_TARGET_VERSION_CODE = 386314341
    const val INSTAGRAM_TARGET_VERSION_CODE_ARMEABI_V7A = 386314340
    const val INSTAGRAM_TARGET_VERSION_CODE_X86_64 = 386314286
    const val INSTAGRAM_TARGET_MIN_SDK = 28

    val INSTAGRAM_TARGET_VERSION_CODES = mapOf(
        SupportedAbi.ARM64_V8A to INSTAGRAM_TARGET_VERSION_CODE,
        SupportedAbi.ARMEABI_V7A to INSTAGRAM_TARGET_VERSION_CODE_ARMEABI_V7A,
        SupportedAbi.X86_64 to INSTAGRAM_TARGET_VERSION_CODE_X86_64,
    )

    fun instagram() = arrayOf(
        Compatibility(
            name = "Instagram",
            packageName = INSTAGRAM_PACKAGE,
            apkFileType = ApkFileType.APK,
            appIconColor = INSTAGRAM_COLOR,
            signatures = setOf(INSTAGRAM_SIGNER_SHA256, META_ROTATED_SIGNER_SHA256),
            targets = listOf(
                AppTarget(
                    version = INSTAGRAM_TARGET_VERSION,
                    versionCodes = INSTAGRAM_TARGET_VERSION_CODES,
                    minSdk = INSTAGRAM_TARGET_MIN_SDK,
                ),
            ),
        ),
    )
}
