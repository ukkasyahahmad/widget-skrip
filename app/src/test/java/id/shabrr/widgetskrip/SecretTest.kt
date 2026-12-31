package id.shabrr.widgetskrip

import org.junit.Assert.*
import org.junit.Test

class SecretTest {
    private val declared = mapOf("TOKEN" to "api.example.com")
    private val values = mapOf("TOKEN" to "rahasia123")

    @Test fun hostCocokDiganti() {
        assertEquals("Bearer rahasia123",
            SecretSubstitution.substitute("Bearer {{secret:TOKEN}}",
                "api.example.com", declared, values))
    }
    @Test fun hostBedaDitolak() {
        assertThrows(IllegalStateException::class.java) {
            SecretSubstitution.substitute("Bearer {{secret:TOKEN}}",
                "jahat.example.com", declared, values)
        }
    }
    @Test fun secretTakTerdaftarDitolak() {
        assertThrows(IllegalStateException::class.java) {
            SecretSubstitution.substitute("{{secret:LAIN}}",
                "api.example.com", declared, values)
        }
    }
    @Test fun namaTerdeteksi() {
        assertEquals(listOf("TOKEN", "API_KEY"),
            SecretSubstitution.namesIn("{{secret:TOKEN}} {{secret:API_KEY}}"))
    }
}
