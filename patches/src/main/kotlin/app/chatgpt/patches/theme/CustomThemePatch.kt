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
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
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
        val darkTargets = mutableListOf<Pair<Int, String>>()
        for ((index, insn) in darkInsns.withIndex()) {
            if (insn !is Instruction51l || insn.opcode != Opcode.CONST_WIDE) continue
            val literal = insn.wideLiteral
            val replacement = MIDNIGHT_BLUE_COMPOSE_MAP[literal] ?: continue
            foundCounts[literal] = (foundCounts[literal] ?: 0) + 1
            val reg = (insn as OneRegisterInstruction).registerA
            darkTargets.add(index to "const-wide v$reg, 0x${replacement.toString(16)}L")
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

        val popoverTargets = mutableListOf<Pair<Int, String>>()
        for ((index, insn) in popoverInsns.withIndex()) {
            if (insn !is Instruction31i || insn.opcode != Opcode.CONST) continue
            if (insn.narrowLiteral == 0xFF212121.toInt()) {
                val reg = (insn as OneRegisterInstruction).registerA
                popoverTargets.add(index to "const v$reg, 0xFF0B1220")
            }
        }
        if (popoverTargets.size != 1) {
            throw PatchException(
                "Custom Theme: expected 1 CONST 0xFF212121 in DILPopoverSheetView.resolveSurfaceColor, found ${popoverTargets.size}",
            )
        }

        for ((index, smali) in darkTargets) {
            darkMethod.replaceInstruction(index, smali)
        }
        for ((index, smali) in popoverTargets) {
            popoverMethod.replaceInstruction(index, smali)
        }
    }
}
