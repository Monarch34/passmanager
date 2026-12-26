package com.passmanager.desktop.app

import java.lang.invoke.MethodType
import jdk.incubator.foreign.CLinker
import jdk.incubator.foreign.FunctionDescriptor
import jdk.incubator.foreign.MemoryAccess
import jdk.incubator.foreign.MemoryAddress
import jdk.incubator.foreign.MemorySegment
import jdk.incubator.foreign.ResourceScope
import jdk.incubator.foreign.SymbolLookup

/**
 * Windows draws the title bar light until the application asks for a dark one, and Java never asks. Windows only.
 *
 * The incubator module is Java 17's; from Java 22 on the same calls are in `java.lang.foreign`.
 */
internal fun setTitleBarDark(windowHandle: Long, dark: Boolean) {
    // By its full path, so that no other file of that name can be loaded.
    System.load(System.getenv("SystemRoot") + "\\System32\\dwmapi.dll")
    val setAttribute = CLinker.getInstance().downcallHandle(
        SymbolLookup.loaderLookup().lookup("DwmSetWindowAttribute").get(),
        MethodType.methodType(
            Int::class.java, MemoryAddress::class.java, Int::class.java, MemoryAddress::class.java, Int::class.java,
        ),
        FunctionDescriptor.of(CLinker.C_INT, CLinker.C_POINTER, CLinker.C_INT, CLinker.C_POINTER, CLinker.C_INT),
    )
    ResourceScope.newConfinedScope().use { scope ->
        val value = MemorySegment.allocateNative(CLinker.C_INT, scope)
        MemoryAccess.setInt(value, if (dark) 1 else 0)
        setAttribute.invokeWithArguments(
            MemoryAddress.ofLong(windowHandle), UseImmersiveDarkMode, value.address(), Int.SIZE_BYTES,
        )
    }
}

private const val UseImmersiveDarkMode = 20
