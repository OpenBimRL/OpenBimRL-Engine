package de.rub.bi.inf.openbimrl.io

import de.rub.bi.inf.openbimrl.ObjectFactory
import de.rub.bi.inf.openbimrl.OpenBIMRLType
import java.io.FileInputStream
import java.io.InputStream
import javax.xml.bind.JAXBContext
import javax.xml.bind.JAXBElement
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants.START_ELEMENT
import javax.xml.stream.XMLStreamReader
import javax.xml.stream.util.StreamReaderDelegate

/**
 * Reads an OpenBimRL document. Only the updated wrapper schema is accepted:
 * root element `OpenBIMRL` or `openBIMRLType`. A bare `BIMRule` document is the
 * previous schema and is rejected.
 */
class UnsupportedSchemaException(message: String) : RuntimeException(message)

object OpenBimRLReader {
    @JvmStatic
    fun readFromFile(path: String): OpenBIMRLType = FileInputStream(path).use { read(it) }

    @JvmStatic
    fun read(stream: InputStream): OpenBIMRLType {
        val raw = XMLInputFactory.newInstance().createXMLStreamReader(stream)
        val reader = RootNormalizingReader(raw)
        try {
            val unmarshaller = JAXBContext.newInstance(ObjectFactory::class.java).createUnmarshaller()
            val value = when (val obj = unmarshaller.unmarshal(reader)) {
                is JAXBElement<*> -> obj.value
                else -> obj
            }
            if (value is OpenBIMRLType) return value
            throw UnsupportedSchemaException(
                "Unsupported OpenBimRL document. Expected root OpenBIMRL or openBIMRLType.",
            )
        } catch (error: Exception) {
            var cause: Throwable? = error
            while (cause != null) {
                if (cause is UnsupportedSchemaException) throw cause
                cause = cause.cause
            }
            throw error
        } finally {
            reader.close()
        }
    }
}

/** Maps the creator export name `openBIMRLType` onto the schema element `OpenBIMRL`. */
private class RootNormalizingReader(reader: XMLStreamReader) : StreamReaderDelegate(reader) {
    private var rootSeen = false

    override fun next(): Int {
        val event = super.next()
        if (!rootSeen && event == START_ELEMENT) {
            rootSeen = true
            if (super.getLocalName() == "BIMRule") {
                throw UnsupportedSchemaException(
                    "Unsupported OpenBimRL schema: bare BIMRule root. Expected OpenBIMRL or openBIMRLType.",
                )
            }
        }
        return event
    }

    override fun getLocalName(): String {
        val name = super.getLocalName()
        return if (name == "openBIMRLType") "OpenBIMRL" else name
    }
}
