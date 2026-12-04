package de.rub.bi.inf.openbimrl

import de.rub.bi.inf.logger.RuleLogger
import de.rub.bi.inf.model.AbstractRuleDefinition
import de.rub.bi.inf.model.ResultObjectGroup
import de.rub.bi.inf.model.RuleSet
import de.rub.bi.inf.nativelib.IfcPointer
import de.rub.bi.inf.openbimrl.functions.VisualizingFunction
import de.rub.bi.inf.openbimrl.utils.FilterInterpreter
import de.rub.bi.inf.openbimrl.visualization.GltfVisualComposer

/** One sub check after a run. Its status is what passes or fails that part of the check. */
data class RecordedSubCheck(
    val name: String,
    val status: String,
    val detail: String,
    /** One line per failed rule, starting with the rule label. */
    val failedRules: List<String> = emptyList(),
    /** Elements or values that did not satisfy a failed rule. */
    val failedItems: List<String> = emptyList(),
)

/** One result set after a run. A size mismatch or a rejected element fails the set. */
data class RecordedResultSet(
    val name: String,
    val elements: String,
    val filter: String,
    val status: String,
    val matched: Int,
    val total: Int,
    val detail: String,
    /** Elements the filter rejected. Empty when the lists could not be aligned. */
    val rejected: List<String> = emptyList(),
)

internal const val MAX_FAILURE_ITEMS = 20

/** Short label for a checked value, including an IFC class and GUID when that is what failed. */
fun describeCheckedValue(value: Any?, depth: Int = 0): String {
    if (value == null) return "—"
    if (depth > 2) return "…"
    return when (value) {
        is IfcPointer -> "${value.type} ${value.guid}".trim().ifBlank { "Ifc element" }
        is Collection<*> -> {
            if (value.isEmpty()) return "empty list"
            val preview = value.take(3).joinToString(", ") {
                describeCheckedValue(it, depth + 1).take(80)
            }
            "${value.size} items: $preview"
        }
        is Map<*, *> -> "${value.size} entries"
        else -> value.toString().replace("\n", " ").take(120)
    }
}

/**
 * Defines the entry-point for execution of an OpenBimRL file, containing precalculations and rules. The check-method
 * is providing the main process for rule checking execution and should be used to run the engine.
 * An instance of [OpenRule] is derived from [RuleSet], containing several sub checks of the typ
 * [OpenSubRule]. The results of the precaluations are executed and stored prior the actual rule check.
 *
 * @author Marcel Stepien, Andre Vonthron (Reworked by Florian Becker)
 */
class OpenRule(modelCheck: ModelCheckType, precalculations: PrecalculationsType?) : RuleSet() {
    private val modelCheck: ModelCheckType
    private var precalculationContext: PrecalculationContext? = null
    private val ruleIDtoValueMap: MutableMap<String, Any?> = HashMap()
    private var lastVisualGlb: ByteArray? = null
    private val recordedResultSets = mutableListOf<RecordedResultSet>()

    fun getVisualGlb(): ByteArray? = lastVisualGlb

    fun recordedSubChecks(): List<RecordedSubCheck> {
        return children.map { child ->
            val subCheck = child as? OpenSubRule
            RecordedSubCheck(
                name = child.getName()?.takeIf { it.isNotBlank() } ?: "Sub check",
                status = child.getCheckedStatus().name,
                detail = child.getCheckingProtocol().trim(),
                failedRules = subCheck?.failedRuleLines() ?: emptyList(),
                failedItems = subCheck?.failedElementLines() ?: emptyList(),
            )
        }
    }

    fun recordedResultSets(): List<RecordedResultSet> = recordedResultSets.toList()

    init {
        this.name = modelCheck.getName()
        this.modelCheck = modelCheck
        this.precalculationContext = PrecalculationContext(precalculations)

        generateRules(modelCheck)
    }


    /**
     * Builds a ResultObjectGroup to be retrieved and displayed custom viewers.
     *
     * @param name
     * @param value
     */
    private fun computeResultsElements(name: String, value: Any?): ResultObjectGroup {
        /*        if (value instanceof Collection<?>) {
            int index = 0;
            for (Object o : (Collection<?>) value) {

                if (o instanceof IfcProduct.Ifc4) {
                    group.getChildren().add(new ResultObject((IIFCProduct) o));
                }


                if (o instanceof Collection<?>) {
                    ResultObjectGroup subGroup = this.computeResultsElements("[" + index + "]", o);
                    group.getChildren().add(subGroup);
                }

                index++;
            }
        }

        if (value instanceof Map<?, ?>) {
            HashMap<String, ResultObjectGroup> tempMap = new HashMap<String, ResultObjectGroup>();

            int mapKeyIndex = 0;
            for (Object key : ((Map<?, ?>) value).keySet()) {
                Object mapValue = ((Map<?, ?>) value).get(key);
                String mapKey = key.toString() + " [" + mapKeyIndex + "]";

                if (tempMap.get(mapKey) == null) {
                    tempMap.put(mapKey, new ResultObjectGroup(key, "Map : " + mapKey));
                    group.getChildren().add(tempMap.get(mapKey));
                }

                if (mapValue instanceof Collection<?>) {
                    int index = 0;
                    for (Object o : (Collection<?>) mapValue) {

                        if (o instanceof IfcProduct.Ifc4) {
                            tempMap.get(mapKey).getChildren().add(new ResultObject((IIFCProduct) o));
                        }

                        if (o instanceof Collection<?>) {
                            ResultObjectGroup subGroup = this.computeResultsElements("[" + index + "]", o);
                            tempMap.get(mapKey).getChildren().add(subGroup);
                        }
                        index++;
                    }
                }
                mapKeyIndex++;
            }
        }*/

        return ResultObjectGroup(name)
    }

    override fun check(logger: RuleLogger) {
        //Reset the check
        this.resultObjects = ArrayList()
        this.checkedStatus = CheckedStatus.UNCHECKED
        this.checkingProtocol = ArrayList()
        this.lastVisualGlb = null
        this.recordedResultSets.clear()

        //Step 1: Build Precalculation
        this.handlePrecalculations(logger)

        //Step 2: Transfer via RuleIdentifier
        val allParametersAvailable = handleRuleIdentifier(logger)

        //Step 3: Execute Rules
        if (allParametersAvailable) {
            handleRuleChecks(logger)
        } else {
            checkingProtocol.add("Some precalculations were not available")
            this.checkedStatus = CheckedStatus.FAILED
        }

        //Step 4: Extract Predefined ResultSet
        this.handleResultSets()
    }

    private fun handlePrecalculations(logger: RuleLogger) {
        val composer = GltfVisualComposer()
        precalculationContext?.graphSortedNodes?.forEach { node ->
            //System.out.println(node.getId()+" (FunctionName): " + node.getFunction());

            // precalculationContext can safely be assumed to have a value since this point can't be reached if it's null
            val nodeProxy = precalculationContext!!.getNodeProxy(node)

            if (nodeProxy.function is VisualizingFunction) {
                nodeProxy.function.setComposer(composer)
            }

            try {
                nodeProxy.execute()
            } catch (e: Exception) {
                e.printStackTrace()
            }

            logger.logNode(
                node.function + node.getId(),
                nodeProxy.getInputEdges().stream().map { obj: EdgeProxy -> obj.currentData }.toArray(),
                nodeProxy.function.results.filterNotNull().toTypedArray()
            )

            node.getOutputs()?.getOutput()?.indices?.forEach { i ->
                val outputValue = nodeProxy.function.results[i]

                //System.out.println(nodeProxy.getNode().getId()+" (Result): "+ outputValue);
                if (outputValue == null) {
                    checkingProtocol.add("Please Check Node ${nodeProxy.node.id} (Type: ${node.getFunction()}): ${outputValue.toString()}")
                }
            }
        }
        lastVisualGlb = composer.toGlb()
    }

    /**
     * @return
     */
    private fun handleRuleIdentifier(logger: RuleLogger): Boolean {
        var allParametersAvailable = true

        modelCheck.getRuleIdentifiers()?.getRuleIdentifier()?.forEach { ri ->
            val sourceId = ri.getSource()
            if (sourceId.isNullOrBlank()) {
                allParametersAvailable = false
                checkingProtocol.add(
                    "RuleIdentifier '${ri.getLabel()}' has no source (not connected to a precalculation node)",
                )
                ruleIDtoValueMap[ri.getLabel()] = null
                return@forEach
            }

            val nodeProxy = precalculationContext?.getNodeProxy(sourceId)
            if (nodeProxy == null) {
                allParametersAvailable = false
                checkingProtocol.add(
                    "RuleIdentifier '${ri.getLabel()}' references missing node '$sourceId'",
                )
                ruleIDtoValueMap[ri.getLabel()] = null
                return@forEach
            }

            val handle = ri.getSourceHandle()
            val results = nodeProxy.function.results
            val value = results.getOrNull(handle)

            logger.logResult(ri.getLabel(), value)

            ruleIDtoValueMap[ri.getLabel()] = value
            if (value == null) {
                allParametersAvailable = false
                checkingProtocol.add(ri.getLabel() + " nicht mit einem Wert belegt!")
            } else {
                checkingProtocol.add(ri.getLabel() + "=" + value)
            }

            //Register results of the precalculation to the result view, for selection and
            val group = this.computeResultsElements("RuleIdentifier: " + ri.getLabel(), value)

            if (group.children.isNotEmpty()) {
                resultObjects.add(group)
            }
        }

        return allParametersAvailable
    }

    private fun handleRuleChecks(logger: RuleLogger) {
        //Execute for all subrules
        var tempStatus = CheckedStatus.WARNING

        for (subRule in getChildren()) {
            subRule.check(logger)

            if (subRule.checkedStatus == CheckedStatus.FAILED) {
                tempStatus = CheckedStatus.FAILED
            } else if (subRule.checkedStatus == CheckedStatus.SUCCESS && tempStatus != CheckedStatus.FAILED) {
                tempStatus = CheckedStatus.SUCCESS
            } else if (subRule.checkedStatus == CheckedStatus.WARNING && tempStatus != CheckedStatus.FAILED && tempStatus != CheckedStatus.SUCCESS) {
                tempStatus = CheckedStatus.WARNING
            }
        }

        this.checkedStatus = tempStatus
    }

    /**
     *
     */
    private fun handleResultSets() {
        modelCheck.getResultSets()?.getResultSet()?.forEach { rs ->
            val markedIfcElement = mutableListOf<IfcPointer>()

            val filterText = rs.getFilter()?.trim()?.takeIf { it.isNotEmpty() }
            val filterList: List<*>? = filterText?.let { FilterInterpreter.interpret(it, ruleIDtoValueMap) }
            val elementsList = mutableListOf<Any?>()

            when (val elements = ruleIDtoValueMap[rs.getElements()]) {
                is Collection<*> -> elementsList.addAll(elements)
                is Any -> elementsList.add(elements)
            }

            val aligned = filterText == null || (filterList != null && filterList.size == elementsList.size)
            if (!aligned) {
                val msg =
                    "Size of elements and filter do not match for ResultSet: ${rs.getName()}( ${elementsList.size} != ${filterList?.size.toString()})"
                checkingProtocol.add(msg)
            }

            var matched = 0
            val rejected = ArrayList<String>()
            var omittedRejections = 0
            for ((index, nO) in elementsList.withIndex()) {

                if (filterList != null) {
                    if (index >= filterList.size) {
                        continue
                    }
                    val maskObj = filterList[index] ?: continue

                    if (maskObj is Boolean && !maskObj) {
                        if (aligned) {
                            if (rejected.size < MAX_FAILURE_ITEMS) rejected.add(describeCheckedValue(nO))
                            else omittedRejections++
                        }
                        continue
                    }
                }

                matched++
                if (nO is IfcPointer) {
                    markedIfcElement.add(nO);
                }
            }

            val accepted = if (aligned) matched else 0
            val status = when {
                !aligned -> "FAILED"
                elementsList.isEmpty() -> "WARNING"
                accepted == elementsList.size -> "SUCCESS"
                else -> "FAILED"
            }
            val detail = when {
                filterText != null && filterList == null ->
                    "Filter \"$filterText\" could not be applied."
                !aligned ->
                    "Filter length ${filterList?.size ?: 0} does not match ${elementsList.size} elements."
                else ->
                    "$accepted of ${elementsList.size} elements passed the filter."
            }
            recordedResultSets.add(
                RecordedResultSet(
                    name = rs.getName()?.takeIf { it.isNotBlank() } ?: "Result set",
                    elements = rs.getElements() ?: "",
                    filter = rs.getFilter() ?: "",
                    status = status,
                    matched = accepted,
                    total = elementsList.size,
                    detail = detail,
                    rejected = if (status == "FAILED" && aligned) {
                        if (omittedRejections > 0) rejected + "… $omittedRejections more" else rejected
                    } else {
                        emptyList()
                    },
                )
            )

            //Register results of the pre-calculation to the result
            val group = this.computeResultsElements(
                "ResultSet: " + rs.getName(),
                null // prev markedIfcElement
            )

            if (group.children.isNotEmpty()) {
                resultObjects.add(group)
            }
        }
    }

    /**
     * @param modelCheck
     */
    fun generateRules(modelCheck: ModelCheckType) {
        val root = ArrayList<AbstractRuleDefinition>()

        val subchecks = modelCheck.getModelSubChecks()
        if (subchecks != null) {
            for (subcheck in subchecks.getModelSubCheck()) {
                val ruleName = subcheck.getName()

                val subrule = OpenSubRule(subcheck, ruleIDtoValueMap)
                subrule.name = ruleName

                this.addChild(subrule)
            }
        }
    }
}
