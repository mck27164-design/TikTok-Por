package app.template.patches.tiktok

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.patch

private val TIKTOK = Compatibility(
    name = "TikTok",
    packageName = "com.zhiliaoapp.musically",
    apkFileType = ApkFileType.APKM,
    appIconColor = 0x000000,
    targets = listOf(AppTarget(version = "48.3.3"))
)

private object MainResumeFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/main/MainActivity;",
    name = "onResume",
    returnType = "V",
    parameters = listOf()
)

@Suppress("unused")
val gramPillPatch = patch(
    name = "Píldora liquid glass",
    description = "Píldora delgada gram en lugar de las pestañas de arriba.",
    default = true
) {
    compatibleWith(TIKTOK)
    extendWith("extensions/extension.mpe")

    execute {
        MainResumeFingerprint.method.addInstructions(
            0,
            "invoke-static/range { p0 .. p0 }, Lapp/template/extension/GramGlassPill;->start(Landroid/app/Activity;)V"
        )
    }
}
