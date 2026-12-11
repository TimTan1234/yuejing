package com.yuejing.reader.core.remote

import java.io.InputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException
import org.w3c.dom.Element
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler

internal fun parseRemoteXml(xml: InputStream, invalidMessage: String): Element {
    try {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            // Some Android JAXP implementations don't recognize the optional Xerces features.
            optionalFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            optionalFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            optionalFeature("http://xml.org/sax/features/external-general-entities", false)
            optionalFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        val document = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> throw SAXException("External XML entities are disabled") }
            setErrorHandler(object : DefaultHandler() {
                override fun error(e: SAXParseException) { throw e }
                override fun fatalError(e: SAXParseException) { throw e }
            })
        }.parse(xml)
        if (document.doctype != null) throw RemoteException.Protocol(invalidMessage)
        return document.documentElement ?: throw RemoteException.Protocol(invalidMessage)
    } catch (_: SAXException) {
        throw RemoteException.Protocol(invalidMessage)
    } catch (_: ParserConfigurationException) {
        throw RemoteException.Protocol(invalidMessage)
    }
}

private fun DocumentBuilderFactory.optionalFeature(name: String, enabled: Boolean) {
    try {
        setFeature(name, enabled)
    } catch (_: ParserConfigurationException) {
        // The resolver and DOCTYPE check also cover parsers without these features.
    }
}

internal fun Element.isElement(namespace: String, name: String): Boolean =
    namespaceURI == namespace && localName == name

internal fun Element.children(namespace: String, name: String): Sequence<Element> = sequence {
    var child = firstChild
    while (child != null) {
        if (child is Element && child.isElement(namespace, name)) yield(child)
        child = child.nextSibling
    }
}

internal fun Element.child(namespace: String, name: String): Element? =
    children(namespace, name).firstOrNull()

internal fun Element.childText(namespace: String, name: String): String? =
    child(namespace, name)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
