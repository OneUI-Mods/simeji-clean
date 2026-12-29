package net.ryuya_dev.simejiclean

import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

internal inline fun <reified T> proxy(handler: InvocationHandler): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java), handler) as T
