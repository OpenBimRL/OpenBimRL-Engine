package de.rub.bi.inf.openbimrl

import de.rub.bi.inf.model.ResultObject
import de.rub.bi.inf.model.ResultObjectGroup
import de.rub.bi.inf.nativelib.IfcPointer

class HandleQuantifierFactory(
    private val checkingProtocol: MutableList<String>,
    private val ruleIDtoValueMap: MutableMap<String, Any?>,
    private val successes: ResultObjectGroup?,
    private val failures: ResultObjectGroup?,
    private val compare: (Any?, Any?, String) -> Boolean,
    private val onCompared: (Boolean, Any?) -> Unit = { _, _ -> },
) {

    private fun checkMask(rule: RuleType, mask: List<*>?, size: Int): Boolean {
        if (mask != null && size != mask.size) {
            this.checkingProtocol.add("Size of the filter does not match for: ${rule.getOperand1()}")
            return false
        }
        return true
    }

    private fun getOperand2(rule: RuleType, index: Int, key: Any? = null): Any? {
        return rule.getOperand2().let {
            when (val op2 = ruleIDtoValueMap[it]) {
                is Map<*, *> -> (op2[key] as? List<*>)?.get(index)
                is Collection<*> -> if (op2 is CharSequence) op2 else op2.toTypedArray()[index]
                null -> it
                else -> op2
            }
        }
    }


    private fun compareInnerList(
        list: Any?,
        rule: RuleType,
        key: Any?
    ): Boolean {
        if (list !is List<*>) return false

        var result = false
        for ((index, item) in list.withIndex()) {
            val op2 = getOperand2(rule, index, key)
            val comp = compare(item, op2, rule.getOperator())
            result = result || comp
            noteElement(comp, item)
        }

        return result
    }

    private fun compareOperand(operand: Any?, op2: Any?, rule: RuleType): Boolean {
        if (operand is Collection<*> && operand !is CharSequence) {
            return operand.any { compareOperand(it, op2, rule) }
        }
        return compare(operand, op2, rule.getOperator())
    }

    private fun publishMask(rule: RuleType, mask: ArrayList<Boolean>) {
        val label = rule.getLabel()?.takeIf { it.isNotBlank() } ?: return
        if (mask.isEmpty()) return
        ruleIDtoValueMap[label] = mask
    }

    fun create(
        operation: (Boolean, Boolean) -> Boolean
    ): (RuleType, List<*>?) -> Boolean {
        return inner@{ rule: RuleType, mask: List<*>? ->
            var result = false

            val newMask = ArrayList<Boolean>(mask?.size ?: 0)

            when (val operands = ruleIDtoValueMap[rule.getOperand1()]) {
                is Map<*, *> -> {
                    if (!checkMask(rule, mask, operands.size)) return@inner false

                    operands.onEachIndexed { index, (key, value) ->
                        val maskItem = mask?.get(index)
                        if (maskItem is Boolean && !maskItem) { // null check implied
                            return@onEachIndexed
                        }

                        val comp = compareInnerList(value, rule, key)

                        newMask.add(comp)
                        result = operation(result, comp)
                    }
                }

                is Collection<*> -> {
                    if (!checkMask(rule, mask, operands.size)) return@inner false

                    for ((index, operand) in operands.withIndex()) {
                        val maskItem = mask?.get(index)
                        if (maskItem is Boolean && !maskItem) { // null check implied
                            continue
                        }

                        val op2 = getOperand2(rule, index)

                        val comp = compareOperand(operand, op2, rule)
                        noteElement(comp, operand)
                        newMask.add(comp)
                        result = operation(result, comp)
                    }
                }
            }

            publishMask(rule, newMask)
            return@inner result


        }
    }

    private fun noteElement(passed: Boolean, operand: Any?) {
        onCompared(passed, operand)
        if (operand !is IfcPointer) return
        val group = if (passed) successes else failures
        val children = group?.children ?: return
        if (children.size >= MAX_FAILURE_ITEMS) return
        children.add(ResultObject(operand))
    }

}