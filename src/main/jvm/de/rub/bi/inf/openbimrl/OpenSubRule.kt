package de.rub.bi.inf.openbimrl

import de.rub.bi.inf.logger.RuleLogger
import de.rub.bi.inf.model.ResultObjectGroup
import de.rub.bi.inf.model.SimpleRule
import de.rub.bi.inf.openbimrl.utils.FilterInterpreter
import java.util.*


class OpenSubRule(
    private val modelSubCheck: ModelSubCheckType,
    private val ruleIDtoValueMap: MutableMap<String, Any?>
) :
    SimpleRule() {
    init {
        this.name = modelSubCheck.name
    }

    private var successes: ResultObjectGroup? = null
    private var failures: ResultObjectGroup? = null
    private val failedRuleNotes = mutableListOf<String>()
    private val failedItems = mutableListOf<String>()
    private var omittedFailures = 0
    /** When true, a false comparison is a failure. notexists records the matches instead. */
    private var captureMisses = true

    /** Rule lines for a failed sub check. Each line starts with the rule label. */
    fun failedRuleLines(): List<String> {
        if (checkedStatus != CheckedStatus.FAILED) return emptyList()
        return failedRuleNotes.toList()
    }

    /** Values that missed a comparison in a failed sub check. */
    fun failedElementLines(): List<String> {
        if (checkedStatus != CheckedStatus.FAILED) return emptyList()
        if (omittedFailures == 0) return failedItems.toList()
        return failedItems + "… $omittedFailures more"
    }

    override fun check(logger: RuleLogger?) {
        // Reset the check
        super.checkedStatus = CheckedStatus.UNCHECKED
        super.checkingProtocol.clear()
        failedRuleNotes.clear()
        failedItems.clear()
        omittedFailures = 0

        successes = ResultObjectGroup("ResultSet: Successfully Checked")
        failures = ResultObjectGroup("ResultSet: Failed Checked")

        //this.checkingProtocol.add("=============Subcheck Protocol===============")

        //this.checkingProtocol.add("=============Subcheck Protocol===============");
        try {
            println("Performing Subcheck: " + modelSubCheck.getName())

            when {
                // executes if not applicable
                !this.isApplicable(modelSubCheck) -> {
                    super.checkingProtocol.add("This subcheck is not applicable for the model.")
                    super.checkedStatus = CheckedStatus.WARNING
                }

                // implied else
                interpretSubCheckRules(modelSubCheck.getRuleOrRules()) -> {
                    super.checkedStatus = CheckedStatus.SUCCESS
                    super.checkingProtocol.add("This rule executed successfully.")
                }

                // if both paths are not taken (not applicable and not interpreted)
                else -> {
                    super.checkedStatus = CheckedStatus.FAILED
                    super.checkingProtocol.add("This rule executed unsuccessfully.")
                }
            }
        } catch (e2: Exception) {
            // sets status to "FAILED" if an error occurred
            super.checkedStatus = CheckedStatus.FAILED
            super.checkingProtocol.add("A error occured. Please revise the code")

            e2.printStackTrace()
        }

        if (successes?.children?.isNotEmpty() == true) {
            resultObjects.add(successes)
        }

        if (failures?.children?.isNotEmpty() == true) {
            resultObjects.add(failures)
        }

        // this.checkingProtocol.add("======================================");
    }

    private fun isApplicable(subCheck: ModelSubCheckType): Boolean {
        if (subCheck.getApplicability() == null) {
            return true //if no applicability is set, allow all
        }

        val parts = subCheck.getApplicability().getRuleOrRules()
        if (parts.isEmpty()) {
            return true
        }
        return parts.all { interpret(it) }
    }

    private fun interpretSubCheckRules(ruleOrRules: List<Any>): Boolean {
        if (ruleOrRules.isEmpty()) return false
        return ruleOrRules.all { interpret(it) }
    }

    private fun interpret(rulesOrFilterOrRule: Any): Boolean {
        return when (rulesOrFilterOrRule) {
            is RuleType -> interpretRule(rulesOrFilterOrRule)
            is RulesType -> interpretRules(rulesOrFilterOrRule)
            else -> false
        }
    }

    private fun interpretRules(rules: RulesType): Boolean {
        val operator = rules.getOperator()

        //evaluate children
        val results = ArrayList<Boolean>()
        for (ruleOrFilterOrRules in rules.getRuleOrRules()) {
            val result = interpret(ruleOrFilterOrRules)
            results.add(result)
        }

        return when (operator) {
            "and" -> results.stream().allMatch { e: Boolean -> e }
            "or" -> results.stream().anyMatch { e: Boolean -> e }
            "xor" -> (results.reduceOrNull { acc: Boolean, value: Boolean -> acc.xor(value) } ?: true)
            else -> throw RuntimeException("operator $operator not found!")
        }
    }

    private fun interpretRule(rule: RuleType): Boolean {
        //Option to add a filter mask if quantifiers are provided
        val mask = rule.getFilter()?.let { FilterInterpreter.interpret(it, ruleIDtoValueMap) }

        val factory = HandleQuantifierFactory(
            checkingProtocol,
            ruleIDtoValueMap,
            successes,
            failures,
            this::compare,
            this::noteCompared,
        )

        val quantifier = rule.getQuantifier()
        captureMisses = quantifier != "notexists"
        val itemMark = failedItems.size
        val omittedMark = omittedFailures
        val passed = when (quantifier) {
            "notexists" -> !factory.create(Boolean::or)(rule, mask)
            "exists" -> factory.create(Boolean::or)(rule, mask)
            "all" -> factory.create(Boolean::and)(rule, mask)
            "null", "undefined", "", null -> handleQuantifierDefault(rule)
            else -> false
        }
        if (passed) {
            while (failedItems.size > itemMark) failedItems.removeAt(failedItems.lastIndex)
            omittedFailures = omittedMark
        } else if (failedRuleNotes.size < MAX_FAILURE_ITEMS) {
            failedRuleNotes.add(describeRuleFailure(rule))
        }
        return passed
    }

    private fun noteCompared(passed: Boolean, operand: Any?) {
        if (captureMisses == passed) return
        if (failedItems.size >= MAX_FAILURE_ITEMS) {
            omittedFailures++
            return
        }
        failedItems.add(describeCheckedValue(operand))
    }

    private fun describeRuleFailure(rule: RuleType): String {
        val label = rule.getLabel()?.takeIf { it.isNotBlank() } ?: "Rule"
        val leftName = rule.getOperand1().orEmpty()
        val rightName = rule.getOperand2().orEmpty()
        val operator = rule.getOperator().orEmpty()
        val quantifier = rule.getQuantifier()?.takeIf { it.isNotBlank() }
        val leftValue = describeCheckedValue(ruleIDtoValueMap[leftName] ?: leftName)
        val rightValue = describeCheckedValue(ruleIDtoValueMap[rightName] ?: rightName)
        val comparison = "$leftName $operator $rightName — $leftValue vs $rightValue"
        return if (quantifier == null) "$label: $comparison" else "$label ($quantifier): $comparison"
    }

    private fun handleQuantifierDefault(rule: RuleType): Boolean {
        val ruleOperand1 = ruleIDtoValueMap[rule.getOperand1()] ?: rule.getOperand1()
        val ruleOperand2 = ruleIDtoValueMap[rule.getOperand2()] ?: rule.getOperand2()

        val passed = when (ruleOperand1) {
            is Boolean -> {
                val operand2 = ruleOperand2.toString().toBoolean()
                compare(ruleOperand1, operand2, rule.getOperator())
            }

            is Double -> {
                val operand2 = ruleOperand2.toString().toDouble()
                compare(ruleOperand1, operand2, rule.getOperator())
            }

            is Int -> {
                val operand2 = ruleOperand2.toString().toInt()
                compare(ruleOperand1, operand2, rule.getOperator())
            }

            else -> compare(
                ruleOperand1.toString(),
                ruleOperand2.toString(),
                rule.getOperator()
            )
        }
        noteCompared(passed, ruleOperand1)
        return passed
    }

    private fun compare(operand1: Any?, operand2: Any?, operator: String): Boolean {
        val operations = mapOf(
            "greaterthan" to { a: Double, b: Double -> a > b },
            "greaterorequals" to { a: Double, b: Double -> a >= b },
            "lessthan" to { a: Double, b: Double -> a < b },
            "lessorequals" to { a: Double, b: Double -> a <= b },
        )

        when (val operatorLC = operator.lowercase(Locale.getDefault())) {
            "equals" -> return ruleValuesEqual(operand1, operand2)

            "includes" -> {
                if (operand1 is Collection<*>) {
                    return operand1.contains(operand2)
                }
                // please fix me why
                val operand1AsNumberGT = operand1.toString().toDouble()
                val operand2AsNumberGT = operand2.toString().toDouble()
                return operand1AsNumberGT > operand2AsNumberGT
            }

            in operations.keys -> {
                val operand1AsNumber = operand1.toString().toDouble()
                val operand2AsNumber = operand2.toString().toDouble()
                return operations[operatorLC]!!(operand1AsNumber, operand2AsNumber)
            }

            else -> throw RuntimeException("operator $operator not found!")
        }
    }
}

fun ruleValuesEqual(operand1: Any?, operand2: Any?): Boolean {
    val left = operand1.toString().lowercase(Locale.getDefault())
    val right = operand2.toString().lowercase(Locale.getDefault())
    if (isBooleanToken(left) && isBooleanToken(right)) {
        return isTrueToken(left) == isTrueToken(right)
    }
    val leftHead = left.substringBeforeLast(':')
    val rightHead = right.substringBeforeLast(':')
    val leftTail = left.substringAfterLast(':')
    val rightTail = right.substringAfterLast(':')
    if (
        ':' in left &&
        ':' in right &&
        leftHead == rightHead &&
        isBooleanToken(leftTail) &&
        isBooleanToken(rightTail)
    ) {
        return isTrueToken(leftTail) == isTrueToken(rightTail)
    }
    return left == right
}

private fun isBooleanToken(value: String): Boolean = value in BOOLEAN_TRUE || value in BOOLEAN_FALSE

private fun isTrueToken(value: String): Boolean = value in BOOLEAN_TRUE

private val BOOLEAN_TRUE = setOf("t", "true", "1")
private val BOOLEAN_FALSE = setOf("f", "false", "0")