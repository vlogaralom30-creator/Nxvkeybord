package com.example

import com.example.language.avro.AvroPhoneticEngine
import org.junit.Assert.*
import org.junit.Test

/**
 * Example local unit test, which will execute on the development machine (host).
 */
class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun `test avro phonetic conversions`() {
    val engine = AvroPhoneticEngine()

    // Independent vowels
    assertEquals("আমি", engine.convertWord("ami"))
    assertEquals("তুমি", engine.convertWord("tumi"))
    assertEquals("ভালো", engine.convertWord("bhalo"))

    // Juktakkhor and clusters
    val bangladesh = engine.convertWord("bangladesh")
    assertTrue(bangladesh.contains("বাংলাদেশ"))

    // Candidates check
    val candidates = engine.getCandidates("kemon")
    assertTrue(candidates.isNotEmpty())
  }
}
