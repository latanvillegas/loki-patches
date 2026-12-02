/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.chatgpt.patches.theme

import app.chatgpt.patches.extras.settingsRowPatch
import app.chatgpt.patches.shared.Constants.COMPATIBILITY_CHATGPT
import app.loki.patches.universal.menuFlagPatch
import app.loki.patches.universal.menuPatch
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction31i
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction51l

private val MIDNIGHT_BLUE_COMPOSE_MAP = mapOf(
    0x00000000FF0D0D0DL to 0x00000000FF080E18L,
    0x00000000FF212121L to 0x00000000FF0B1220L,
    0x00000000FF303030L to 0x00000000FF111E30L,
    0x00000000FF414141L to 0x00000000FF20334DL,
)

private val darkThemeBuilderFingerprint = Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "Lwdr;",
    parameters = listOf("La9r;"),
    custom = match@{ method, classDef ->
        classDef.type == "Lbxd1;" && method.name == "G"
    },
)

// This is the actual sidebar Surface, not the shared theme token. Keep other consumers intact.
private val sidebarContainerFingerprint = Fingerprint(
    returnType = "V",
    parameters = listOf(
        "Lb571;", "I", "Z", "Z", "Z", "Lkur;", "Lfep0;", "Ljava/lang/String;",
        "Ljava/lang/String;", "Lkotlin/jvm/functions/Function2;", "Lx6s;", "I",
    ),
    custom = { method, classDef -> classDef.type == "Lr471;" && method.name == "b" },
)

private fun Instruction.isField(owner: String, name: String, type: String): Boolean {
    val ref = (this as? ReferenceInstruction)?.reference as? FieldReference ?: return false
    return ref.definingClass == owner && ref.name == name && ref.type == type
}

private fun Instruction.isMethod(owner: String, name: String, result: String, vararg params: String): Boolean {
    val ref = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return ref.definingClass == owner && ref.name == name && ref.returnType == result &&
        ref.parameterTypes.map { it.toString() } == params.toList()
}

// Require the specific theme-load chain, the saved wide color, and its Surface consumer.
// The transparent path never passes through this injection.
private fun sidebarColorLoad(code: List<Instruction>): Int {
    val targets = (4 until code.size).filter { i ->
        val current = code[i] as? TwoRegisterInstruction ?: return@filter false
        val parent = code[i - 1] as? TwoRegisterInstruction ?: return@filter false
        val result = code[i - 2] as? OneRegisterInstruction ?: return@filter false
        current.opcode == Opcode.IGET_WIDE &&
            current.registerA == 4 && current.registerB == 0 &&
            code[i].isField("Lfcr;", "c", "J") &&
            parent.opcode == Opcode.IGET_OBJECT &&
            parent.registerA == 0 && parent.registerB == 0 &&
            code[i - 1].isField("Lwdr;", "c", "Lfcr;") &&
            result.opcode == Opcode.MOVE_RESULT_OBJECT && result.registerA == 0 &&
            code[i - 3].opcode == Opcode.INVOKE_STATIC &&
            code[i - 3].isMethod("Lpka1;", "w", "Lwdr;", "Lx6s;")
    }
    if (targets.size != 1) {
        throw PatchException("Custom Theme: expected one sidebar background token load, found ${targets.size}")
    }
    val target = targets.single()
    val savesColor = (maxOf(0, target - 80) until target).any { i ->
        val insn = code[i] as? TwoRegisterInstruction
        insn != null && insn.opcode == Opcode.MOVE_WIDE_FROM16 &&
            insn.registerA == 16 && insn.registerB == 4
    }
    val surfaceCalls = (target + 1 until minOf(code.size, target + 160)).filter { i ->
        code[i].opcode == Opcode.INVOKE_STATIC_RANGE &&
            code[i].isMethod("Lz8t;", "e", "V", "Lfep0;", "Lh061;", "J", "J",
                "F", "F", "Li7b;", "Lkotlin/jvm/functions/Function0;", "Z", "Lkur;", "Lx6s;", "I", "I")
    }
    if (!savesColor || surfaceCalls.size != 1) {
        throw PatchException("Custom Theme: sidebar Surface data-flow anchors changed")
    }
    val surfaceCall = surfaceCalls.single()
    val restoresColor = (target + 1 until surfaceCall).any { i ->
        val insn = code[i] as? TwoRegisterInstruction
        insn != null && insn.opcode == Opcode.MOVE_WIDE_FROM16 &&
            insn.registerA == 2 && insn.registerB == 16
    }
    if (!restoresColor) throw PatchException("Custom Theme: sidebar Surface color argument changed")
    return target
}

private val valdiPopoverSurfaceFingerprint = Fingerprint(
    accessFlags = listOf(AccessFlags.PRIVATE, AccessFlags.FINAL),
    returnType = "I",
    parameters = listOf("Landroid/content/Context;", "Z"),
    custom = match@{ method, classDef ->
        classDef.type == "Lcom/openai/valdi/dil/widgets/DILPopoverSheetView;" &&
            method.name == "resolveSurfaceColor"
    },
)

@Suppress("unused")
val customThemePatch = bytecodePatch(
    name = "Tema personalizado",
    description = "Reemplaza las superficies gris oscuro de ChatGPT con el tema Midnight Blue sin alterar su funcionalidad.",
    default = false,
) {
    category("Declutter")
    compatibleWith(COMPATIBILITY_CHATGPT)
    dependsOn(menuFlagPatch("app.loki.menu.customtheme"))
    dependsOn(menuPatch)
    dependsOn(settingsRowPatch)

    execute {
        val darkMethod = darkThemeBuilderFingerprint.method
        val darkInsns = darkMethod.implementation?.instructions
            ?: throw PatchException("Custom Theme: Lbxd1;->G(La9r;)Lwdr; has no implementation")

        val foundCounts = mutableMapOf<Long, Int>()
        val darkTargets = mutableListOf<Triple<Int, String, Int>>()
        for ((index, insn) in darkInsns.withIndex()) {
            if (insn !is Instruction51l || insn.opcode != Opcode.CONST_WIDE) continue
            val literal = insn.wideLiteral
            val replacement = MIDNIGHT_BLUE_COMPOSE_MAP[literal] ?: continue
            foundCounts[literal] = (foundCounts[literal] ?: 0) + 1
            val reg = (insn as OneRegisterInstruction).registerA
            darkTargets.add(Triple(index, "const-wide v$reg, 0x${replacement.toString(16)}L", reg))
        }

        for (expected in MIDNIGHT_BLUE_COMPOSE_MAP.keys) {
            val count = foundCounts[expected] ?: 0
            if (count != 1) {
                throw PatchException(
                    "Custom Theme: expected 1 CONST_WIDE 0x${expected.toString(16)}L in Lbxd1;->G(La9r;)Lwdr;, found $count",
                )
            }
        }

        val popoverMethod = valdiPopoverSurfaceFingerprint.method
        val popoverInsns = popoverMethod.implementation?.instructions
            ?: throw PatchException("Custom Theme: DILPopoverSheetView.resolveSurfaceColor has no implementation")

        val popoverTargets = mutableListOf<Triple<Int, String, Int>>()
        for ((index, insn) in popoverInsns.withIndex()) {
            if (insn !is Instruction31i || insn.opcode != Opcode.CONST) continue
            if (insn.narrowLiteral == 0xFF212121.toInt()) {
                val reg = (insn as OneRegisterInstruction).registerA
                popoverTargets.add(Triple(index, "const v$reg, 0xFF0B1220", reg))
            }
        }
        if (popoverTargets.size != 1) {
            throw PatchException(
                "Custom Theme: expected 1 CONST 0xFF212121 in DILPopoverSheetView.resolveSurfaceColor, found ${popoverTargets.size}",
            )
        }

        val sidebarMethod = sidebarContainerFingerprint.method
        val sidebarInsns = sidebarMethod.implementation?.instructions?.toList()
            ?: throw PatchException("Custom Theme: sidebar container has no implementation")
        val sidebarTarget = sidebarColorLoad(sidebarInsns)

        // Insert from the end so previously validated instruction indices remain valid.
        for ((index, smali, reg) in darkTargets.sortedByDescending { it.first }) {
            darkMethod.replaceInstruction(index, smali)
            darkMethod.addInstructions(
                index + 1,
                """
                    invoke-static/range {v$reg .. v${reg + 1}}, Lapp/loki/extension/ChatGPTPalettes;->builderColor(J)J
                    move-result-wide v$reg
                """.trimIndent(),
            )
        }
        for ((index, smali, reg) in popoverTargets) {
            popoverMethod.replaceInstruction(index, smali)
            popoverMethod.addInstructions(
                index + 1,
                """
                    invoke-static/range {v$reg .. v$reg}, Lapp/loki/extension/ChatGPTPalettes;->color(I)I
                    move-result v$reg
                """.trimIndent(),
            )
        }
        // sRGB Compose Color is ARGB in the high 32 bits. No shared field is written.
        sidebarMethod.addInstructions(
            sidebarTarget + 1,
            """
                invoke-static/range {v4 .. v5}, Lapp/loki/extension/ChatGPTExtras;->sidebarAmoledColor(J)J
                move-result-wide v4
            """.trimIndent(),
        )
    }
}
