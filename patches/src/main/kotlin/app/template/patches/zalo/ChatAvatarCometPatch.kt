package app.template.patches.zalo

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction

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
    val avatar = context.mutableClassDefBy("Lcom/zing/zalo/ui/chat/chatrow/ChatRow;")
    val draw = avatar.methods.single {
        it.name == "onDraw" && it.parameterTypes == listOf("Landroid/graphics/Canvas;")
    }
    val hook = "Lapp/template/extension/zalo/ui/ChatAvatarComet;->drawRowAvatarAndRestore(Landroid/view/View;Landroid/graphics/Canvas;)V"
    val references = draw.implementation!!.instructions.map {
        (it as? ReferenceInstruction)?.reference?.toString()
    }
    if (hook !in references) {
        val restore = references.indices.single { references[it] == "Landroid/graphics/Canvas;->restore()V" }
        val original = draw.implementation!!.instructions.elementAt(restore) as FiveRegisterInstruction
        check(original.registerCount == 1 && original.registerC == 2)
        draw.replaceInstruction(restore, "invoke-static {v1, v2}, $hook")
    }
    attachNezumiSettings("attachAvatarComet")
}
