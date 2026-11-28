package panamagl.platform;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import org.junit.Test;

/** The environment of the process, as read by native code : runs on every OS. */
public class TestNativeEnvironment {
  @Test
  public void variableSetIsSeenByNativeCodeAndBySettings() {
    String name = "PANAMAGL_TEST_" + System.nanoTime();
    assertTrue(NativeEnvironment.get(name).isEmpty());

    NativeEnvironment.set(name, "value 1");

    // getenv of the C library (environment block on Windows), as Mesa or the Vulkan loader read it
    assertEquals("value 1", NativeEnvironment.get(name).get());
    // the settings of PanamaGL see it too (System.getenv may not : the JDK copies the environment
    // at its first call)
    assertEquals("value 1", Settings.env(name).get());

    // When changing it
    NativeEnvironment.set(name, "value 2");
    assertEquals("value 2", NativeEnvironment.get(name).get());
    assertEquals("value 2", Settings.env(name).get());
  }

  @Test
  public void invalidNamesAreRejected() {
    for (String name : new String[] {"", "A=B"}) {
      try {
        NativeEnvironment.set(name, "x");
        fail(name);
      } catch (IllegalArgumentException expected) {
        // expected
      }
    }
  }
}
