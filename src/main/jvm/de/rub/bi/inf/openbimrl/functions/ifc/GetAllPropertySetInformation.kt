package de.rub.bi.inf.openbimrl.functions.ifc

import de.rub.bi.inf.nativelib.IfcPointer
import de.rub.bi.inf.openbimrl.NodeProxy
import de.rub.bi.inf.openbimrl.functions.AbstractFunction
import de.rub.bi.inf.openbimrl.functions.annotations.FunctionInput
import de.rub.bi.inf.openbimrl.functions.annotations.FunctionOutput
import de.rub.bi.inf.openbimrl.functions.annotations.OpenBIMRLFunction

@OpenBIMRLFunction(
    description = "Lists every property of an IFC element as Pset:Name:Value. A list of elements yields one list per element.",
)
class GetAllPropertySetInformation(nodeProxy: NodeProxy) : AbstractFunction(nodeProxy) {

    @FunctionInput(0)
    lateinit var ifcElement: Any

    @FunctionOutput(0, name = "Map of PropertyInfo")
    var propertySetInformation: Any? = null

    override fun execute() {
        val input = ifcElement
        propertySetInformation = if (input is IfcPointer) {
            propertyInfoEntries(input.properties)
        } else if (input is Collection<*> && input !is CharSequence) {
            input.map { element ->
                if (element is IfcPointer) propertyInfoEntries(element.properties) else emptyList<String>()
            }
        } else {
            null
        }
    }
}

fun propertyInfoEntries(properties: Map<String, Map<String, String>>): List<String> {
    val entries = ArrayList<String>()
    for ((setName, values) in properties) {
        for ((name, value) in values) {
            entries.add("$setName:$name:$value")
        }
    }
    return entries
}
