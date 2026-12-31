package com.ruttilat.studio.data

/** Reads the resources in the chosen language. The tests of the plain logic put a reader of the same files in its place. */
internal object InterfaceWords {
    fun text(id: Int, values: Array<out Any?>): String = InterfaceText.resources().run { if (values.isEmpty()) getString(id) else getString(id, *values) }
    fun counted(id: Int, count: Int, values: Array<out Any?>): String = InterfaceText.resources().getQuantityString(id, count, *values)
    fun list(id: Int): List<String> = InterfaceText.resources().getStringArray(id).asList()
}
