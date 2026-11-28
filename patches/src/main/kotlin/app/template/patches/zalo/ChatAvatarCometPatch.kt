package app.template.patches.zalo

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

@Suppress("unused")
val chatAvatarCometPatch = bytecodePatch(
    name = "Chat avatar comet",
    description = "Adds an optional animated border to message avatars, with colors in Pro Setting.",
    default = true,
) {
    compatibleWith(Compatibility(
        name = "Zalo",
        packageName = "com.zing.zalo",
        apkFileType = ApkFileType.APKM,
        targets = listOf(AppTarget(version = "26.11.01")),
    ))
    extendWith("extensions/extension.mpe")
    execute { installChatAvatarComet() }
}

context(context: BytecodePatchContext)
internal fun installChatAvatarComet() {
    val avatar = context.mutableClassDefBy("Lcom/zing/zalo/ui/widget/GroupAvatarView;")
    val draw = avatar.methods.single {
        it.name == "onDraw" && it.parameterTypes == listOf("Landroid/graphics/Canvas;")
    }
    val hook = "Lapp/template/extension/zalo/ui/ChatAvatarComet;->restoreAndDraw(Landroid/view/View;Landroid/graphics/Canvas;)V"
    val references = draw.implementation!!.instructions.map {
        (it as? ReferenceInstruction)?.reference?.toString()
    }
    if (hook !in references) {
        val restore = references.indices.single { references[it] == "Landroid/graphics/Canvas;->restore()V" }
        draw.replaceInstruction(restore, "invoke-static {p0, p1}, $hook")
    }
    attachNezumiSettings("attachAvatarComet")
}
