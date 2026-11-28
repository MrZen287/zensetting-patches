package app.template.patches.zalo

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private object NativeTabBar : Fingerprint(
    definingClass = "Lcom/zing/zalo/ui/maintab/MainTabView;",
    filters = listOf(fieldAccess(opcode = Opcode.IPUT_OBJECT, name = "v1",
        type = "Lcom/zing/zalo/ui/maintab/widget/CustomMainTab;")),
)

@Suppress("unused")
val glassTabBarPatch = bytecodePatch(
    name = "Light glass navigation bar",
    description = "Adds a lightly translucent capsule behind the original bottom tabs. On by default in Pro Setting.",
    default = true,
) {
    compatibleWith(Compatibility(
        name = "Zalo",
        packageName = "com.zing.zalo",
        apkFileType = ApkFileType.APKM,
        targets = listOf(AppTarget(version = "26.11.01")),
    ))
    extendWith("extensions/extension.mpe")
    execute {
        val method = NativeTabBar.matchAll(1..1).single().method
        val code = checkNotNull(method.implementation).instructions.toList()
        val index = code.indices.single {
            code[it].opcode == Opcode.IPUT_OBJECT &&
                (code[it] as? ReferenceInstruction)?.reference?.toString() ==
                "Lcom/zing/zalo/ui/maintab/MainTabView;->v1:Lcom/zing/zalo/ui/maintab/widget/CustomMainTab;"
        }
        val register = (code[index] as TwoRegisterInstruction).registerA
        method.addInstructions(index + 1,
            "invoke-static/range {v$register .. v$register}, Lapp/template/extension/zalo/ui/GlassTabBar;->attach(Landroid/view/View;)V")
        attachNezumiSettings("attachGlassTabBar")
    }
}
