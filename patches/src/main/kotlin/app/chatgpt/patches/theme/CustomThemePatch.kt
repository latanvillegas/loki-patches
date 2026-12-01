/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.chatgpt.patches.theme

import app.chatgpt.patches.shared.Constants.COMPATIBILITY_CHATGPT
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction31i
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction51l
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private val MIDNIGHT_BLUE_COMPOSE_MAP = mapOf(
    0x00000000FF0D0D0DL to 0x00000000FF080E18L,
    0x00000000FF212121L to 0x00000000FF0B1220L,
    0x00000000FF303030L to 0x00000000FF111E30L,
    0x00000000FF414141L to 0x00000000FF20334DL,
)

private val darkThemeBuilderFingerprint = Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    custom = match@{ method, _ ->
        if (method.parameterTypes.size != 1) return@match false
        val insns = method.implementation?.instructions ?: return@match false
        val literals = insns.filterIsInstance<Instruction51l>()
            .filter { it.opcode == Opcode.CONST_WIDE }
            .map { it.wideLiteral }
            .toSet()
        if (!MIDNIGHT_BLUE_COMPOSE_MAP.keys.all { it in literals }) return@match false
        insns.any { insn ->
            if (insn.opcode != Opcode.INVOKE_STATIC_RANGE && insn.opcode != Opcode.INVOKE_STATIC) return@any false
            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@any false
            ref.returnType == "J" && ref.parameterTypes.size == 1 && ref.parameterTypes[0].toString() == "J"
        }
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
    name = "Custom Theme",
    description = "Replaces ChatGPT's dark gray surfaces with the Midnight Blue theme without altering functionality.",
    default = false,
) {
    category("Declutter")
    compatibleWith(COMPATIBILITY_CHATGPT)

    execute {
        val darkMethod = darkThemeBuilderFingerprint.method
        val darkInsns = darkMethod.implementation?.instructions
            ?: throw PatchException("Custom Theme: darkThemeBuilderFingerprint has no implementation")

        val darkTargets = mutableListOf<Pair<Int, String>>()
        for ((index, insn) in darkInsns.withIndex()) {
            if (insn !is Instruction51l || insn.opcode != Opcode.CONST_WIDE) continue
            val replacement = MIDNIGHT_BLUE_COMPOSE_MAP[insn.wideLiteral] ?: continue
            val reg = (insn as OneRegisterInstruction).registerA
            darkTargets.add(index to "const-wide v$reg, 0x${replacement.toString(16)}L")
        }
        if (darkTargets.size != MIDNIGHT_BLUE_COMPOSE_MAP.size) {
            throw PatchException(
                "Custom Theme: expected ${MIDNIGHT_BLUE_COMPOSE_MAP.size} surface constants in ${darkMethod.name}, found ${darkTargets.size}",
            )
        }

        val popoverMethod = valdiPopoverSurfaceFingerprint.method
        val popoverInsns = popoverMethod.implementation?.instructions
            ?: throw PatchException("Custom Theme: valdiPopoverSurfaceFingerprint has no implementation")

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
                "Custom Theme: expected 1 dark surface constant in resolveSurfaceColor, found ${popoverTargets.size}",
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
