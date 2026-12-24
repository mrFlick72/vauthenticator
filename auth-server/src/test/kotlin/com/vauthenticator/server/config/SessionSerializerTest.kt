package com.vauthenticator.server.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable

class SessionSerializerTest {

    private val serializer = SessionConfig()
        .apply { setBeanClassLoader(SessionSerializerTest::class.java.classLoader) }
        .springSessionDefaultRedisSerializer()

    /** Stands for a class of a library that does something harmful when it is read. */
    class Planted : Serializable {
        private fun readObject(stream: ObjectInputStream) {
            stream.defaultReadObject()
            wasRead = true
        }

        companion object {
            var wasRead = false
        }
    }

    @Test
    fun `an object no session holds is dropped before it is built, also inside one a session holds`() {
        listOf(Planted(), hashSetOf(Planted()), arrayOf(Planted())).forEach {
            assertThat(serializer.deserialize(serialized(it))).isNull()
        }
        assertThat(Planted.wasRead).isFalse()
    }

    private fun serialized(value: Any) =
        ByteArrayOutputStream().also { ObjectOutputStream(it).writeObject(value) }.toByteArray()
}
