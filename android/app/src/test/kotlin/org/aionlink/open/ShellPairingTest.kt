package org.aionlink.open
import org.junit.Assert.*
import org.junit.Test
class ShellPairingTest {
 @Test fun plainStatusSearching() { ShellPairing.port=-1; ShellPairing.paired=false; ShellPairing.status="Shell pairing: searching"; assertTrue(ShellPairing.plainStatus().contains("searching")) }
 @Test fun plainStatusFound() { ShellPairing.port=12345; ShellPairing.paired=false; assertTrue(ShellPairing.plainStatus().contains("Enter the 6-digit")) }
}
