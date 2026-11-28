package panamagl.platform.linux;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.function.Supplier;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import panamagl.offscreen.FBO;
import panamagl.opengl.GL;

/**
 * GLUT functions of {@link GL_linux} with a headless EGL context : GLUT is initialized at the first
 * GLUT call when an X display is available, and an explicit exception is thrown otherwise, instead
 * of freeglut terminating the JVM.
 */
// GLUT is initialized once per JVM : check the case without display first
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class TestGLUT_linux extends LinuxTest {
  static final int W = 64;
  static final int H = 64;

  @Test
  public void test1_withoutDisplay_GLUTFunctionsThrowAnExplicitException() {
    if (!checkPlatform())
      return;
    Assume.assumeFalse("GLUT already initialized in this JVM", GLUT_linux.isInitialized());

    Supplier<String> display = GLUT_linux.display;
    GLUT_linux.display = () -> null;

    try {
      GL_linux gl = new GL_linux();
      gl.glutSolidTeapot(0.5);
      Assert.fail("expect an exception");
    } catch (UnsupportedOperationException e) {
      Assert.assertTrue(e.getMessage(), e.getMessage().contains("DISPLAY"));
      Assert.assertFalse(GLUT_linux.isInitialized());
    } finally {
      GLUT_linux.display = display;
    }
  }
}
