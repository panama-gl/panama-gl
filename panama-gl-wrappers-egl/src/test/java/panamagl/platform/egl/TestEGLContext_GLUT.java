package panamagl.platform.egl;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;
import panamagl.offscreen.FBO;
import panamagl.opengl.GL;
import panamagl.platform.linux.GLUT_linux;

/**
 * On Linux with an X display, the GLUT functions of the GL binding work in an EGL context : GLUT is
 * initialized on demand. Without display, they throw an explicit exception (see TestGLUT_linux).
 */
public class TestEGLContext_GLUT {
  static final int W = 64;
  static final int H = 64;

  @Test
  public void glutDrawsInTheEGLContext() {
    Assume.assumeTrue("Linux only", EGLLibraries.OS.current() == EGLLibraries.OS.LINUX);
    Assume.assumeTrue("No X display", GLUT_linux.hasDisplay());

    EGLContext context = new EGLContext();
    context.init();

    try {
      GL gl = new PanamaGLFactory_egl().newGL();
      FBO fbo = new PanamaGLFactory_egl().newFBO(W, H);
      fbo.prepare(gl);

      gl.glViewport(0, 0, W, H);
      gl.glClearColor(1, 1, 1, 1);
      gl.glClear(GL.GL_COLOR_BUFFER_BIT | GL.GL_DEPTH_BUFFER_BIT);
      gl.glColor3f(0, 0, 1);

      // When drawing a GLUT teapot : GLUT is initialized on demand
      gl.glutSolidTeapot(0.5);

      // Then
      Assert.assertTrue(GLUT_linux.isInitialized());
      Assert.assertEquals(GL.GL_NO_ERROR, gl.glGetError());

      MemorySegment pixels = fbo.readPixels(gl);
      int blue = 0;
      for (int i = 0; i < W * H; i++) {
        int b = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, i * 4L));
        int r = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, i * 4L + 2));
        if (b > 128 && r < 64)
          blue++;
      }
      Assert.assertTrue("teapot pixels : " + blue, blue > 100);

      fbo.release(gl);
    } finally {
      context.destroy();
    }
  }
}
