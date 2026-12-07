package nl.tader.network

import org.junit.Assert.assertEquals
import org.junit.Test

class HttpFailureTest {
 @Test fun showsOnlyKnownUsefulErrorCodes(){
  assertEquals("Serverfout 403 (email_account_disabled)",serverFailure(403,"email_account_disabled\n"))
  assertEquals("Serverfout 403 (permission_denied)",serverFailure(403,"permission_denied"))
  assertEquals("Serverfout 403 (cloudflare_1010)",serverFailure(403,"error code: 1010"))
  assertEquals("Serverfout 403",serverFailure(403,"secret user data"))
  assertEquals("Serverfout 500",serverFailure(500,"internal details"))
 }
}
