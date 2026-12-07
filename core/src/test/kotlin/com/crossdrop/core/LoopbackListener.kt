package com.crossdrop.core

import java.net.InetAddress
import java.net.ServerSocket

/**
 * A listener for tests that connect to 127.0.0.1. `ServerSocket(0)` listens on every address, and macOS may give it a port some other
 * program already holds on 127.0.0.1 alone: the test's connection then goes to that program and the test fails or hangs.
 */
fun loopbackListener(): ServerSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
