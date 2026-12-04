package de.rub.bi.inf.openbimrl.functions.ifc

import de.rub.bi.inf.openbimrl.HandleQuantifierFactory
import de.rub.bi.inf.openbimrl.RuleType
import de.rub.bi.inf.openbimrl.ruleValuesEqual
import de.rub.bi.inf.openbimrl.utils.FilterInterpreter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PropertyInfoRuleMaskTest {

    @Test
    fun `a list of elements becomes one property triple list per element`() {
        val entries = propertyInfoEntries(
            mapOf("Pset_WallCommon" to mapOf("LoadBearing" to "1")),
        )

        assertEquals(listOf("Pset_WallCommon:LoadBearing:1"), entries)
        assertTrue(ruleValuesEqual(entries.single(), "Pset_WallCommon:LoadBearing:true"))
    }

    @Test
    fun `exists stores a per element mask the result set filter can combine`() {
        val values = HashMap<String, Any?>()
        values["propertyInfos"] = listOf(
            propertyInfoEntries(mapOf("Pset_WallCommon" to mapOf("LoadBearing" to "1"))),
            propertyInfoEntries(mapOf("Pset_WallCommon" to mapOf("LoadBearing" to "0"))),
        )
        values["ifcTypes"] = listOf("IfcWall", "IfcDoor")

        val factory = HandleQuantifierFactory(
            checkingProtocol = mutableListOf(),
            ruleIDtoValueMap = values,
            successes = null,
            failures = null,
            compare = { left, right, operator ->
                operator == "equals" && ruleValuesEqual(left, right)
            },
        )

        assertTrue(
            factory.create(Boolean::or)(
                rule("check03", "propertyInfos", "Pset_WallCommon:LoadBearing:true"),
                null,
            ),
        )
        assertTrue(factory.create(Boolean::or)(rule("check05", "ifcTypes", "IfcWall"), null))

        @Suppress("UNCHECKED_CAST")
        val filterValues = values as Map<String, Any>
        assertEquals(listOf(true, false), FilterInterpreter.interpret("check05 AND check03", filterValues))
    }

    @Test
    fun `a missing rule fails that filter clause instead of throwing`() {
        val values = HashMap<String, Any>()
        values["check05"] = arrayListOf(true, false)

        assertEquals(listOf(false, false), FilterInterpreter.interpret("check05 AND check03", values))
    }

    private fun rule(label: String, left: String, right: String): RuleType {
        val rule = RuleType()
        rule.setLabel(label)
        rule.setOperator("equals")
        rule.setOperand1(left)
        rule.setOperand2(right)
        return rule
    }
}