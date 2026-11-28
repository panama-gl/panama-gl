/*******************************************************************************
 * Copyright (c) 2022, 2023 Martin Pernollet & contributors.
 *
 * This library is free software; you can redistribute it and/or modify it under the terms of the
 * GNU Lesser General Public License as published by the Free Software Foundation; either version
 * 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
 * even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License along with this library;
 * if not, write to the Free Software Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA
 * 02110-1301, USA
 *******************************************************************************/
package panamagl.platform.egl;

import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.function.Consumer;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import panamagl.offscreen.FBO;
import panamagl.opengl.GL;
import panamagl.platform.natives.NativeBundle;

/**
 * {@link GL_windows_egl} : the Windows binding resolving every function with EGL. Its OpenGL 1.x
 * and GLU functions have no type depending on the ABI (no C <code>long</code>), so these tests run
 * it on every OS with EGL ; on Linux, they also check the GLU of Java against the GLU library.
 */
public class TestGL_windows_egl {
  static final int W = 64;
  static final int H = 64;

  /** Names each test before it runs : a native crash kills the JVM before any report. */
  @org.junit.Rule
  public org.junit.rules.TestWatcher names = new org.junit.rules.TestWatcher() {
    @Override
    protected void starting(org.junit.runner.Description description) {
      System.err.println("TestGL_windows_egl : " + description.getMethodName());
      System.err.flush();
    }
  };

  @Before
  public void eglPlatform() {
    if (EGLLibraries.OS.current() == EGLLibraries.OS.WINDOWS)
      Assume.assumeTrue("Mesa for Windows not in the classpath", NativeBundle.exists("mesa-d3d12"));
  }

  @Test
  public void everyOpenGLFunctionComesFromEGL() {
    EGLContext context = new EGLContext();
    context.init();
    try {
      GL gl = new GL_windows_egl(new GLFunctionLoader_egl());

      // The OpenGL 1.x functions see the EGL context : glGetString of opengl32.dll returns NULL
      MemorySegment version = gl.glGetString(GL.GL_VERSION);
      Assert.assertNotEquals(0, version.address());
      Assert.assertEquals(context.getVersion(), version.getString(0));

      // Surfaceless : no default framebuffer
      gl.glClear(GL.GL_COLOR_BUFFER_BIT);
      if (EGLContext.Platform.SURFACELESS.equals(context.getPlatform()))
        Assert.assertEquals(GL.GL_INVALID_FRAMEBUFFER_OPERATION, gl.glGetError());

      // Immediate mode in a FBO
      FBO fbo = new PanamaEGLFactory().newFBO(W, H);
      fbo.prepare(gl);
      gl.glViewport(0, 0, W, H);
      gl.glClearColor(1, 1, 1, 1);
      gl.glClear(GL.GL_COLOR_BUFFER_BIT | GL.GL_DEPTH_BUFFER_BIT);
      gl.glMatrixMode(GL.GL_PROJECTION);
      gl.glLoadIdentity();
      gl.gluOrtho2D(-1, 1, -1, 1);
      gl.glMatrixMode(GL.GL_MODELVIEW);
      gl.glLoadIdentity();
      gl.glBegin(GL.GL_TRIANGLES);
      gl.glColor3f(1, 0, 0);
      gl.glVertex3f(-1, -1, 0);
      gl.glVertex3f(1, -1, 0);
      gl.glVertex3f(0, 1, 0);
      gl.glEnd();
      Assert.assertEquals(GL.GL_NO_ERROR, gl.glGetError());

      MemorySegment pixels = fbo.readPixels(gl);
      Assert.assertArrayEquals(new int[] {0, 0, 255, 255}, TestEGLContext.bgra(pixels, W / 2, H / 3));
      Assert.assertArrayEquals(new int[] {255, 255, 255, 255}, TestEGLContext.bgra(pixels, 1, H - 2));
      fbo.release(gl);
    } finally {
      context.destroy();
    }
  }

  /**
   * The GLU library used as reference : the GLU of SGI shipped by the Linux distributions. On
   * Windows, glu32.dll does not see the EGL context ; on macOS, the libGLU of Homebrew (mesa-glu)
   * crashed in gluSphereCTX (SIGSEGV at a NULL address, macOS 15 Intel) when called with an EGL
   * context current.
   */
  static void assumeReferenceGLU() {
    Assume.assumeTrue("The GLU of reference is the one of Linux",
        EGLLibraries.OS.current() == EGLLibraries.OS.LINUX);
  }

  @Test
  public void gluOfJavaGivesTheMatricesOfTheGLULibrary() {
    assumeReferenceGLU();
    EGLContext context = new EGLContext();
    context.init();
    try (Arena arena = Arena.ofConfined()) {
      GL lib = new PanamaEGLFactory().newGL();
      GL inJava = new GL_windows_egl(new GLFunctionLoader_egl());
      MemorySegment viewport = arena.allocateFrom(JAVA_INT, 10, 20, 640, 480);

      assertSameMatrix(lib, inJava, GL.GL_PROJECTION, GL.GL_PROJECTION_MATRIX,
          gl -> gl.gluPerspective(45, 4 / 3., 0.1, 100));
      assertSameMatrix(lib, inJava, GL.GL_PROJECTION, GL.GL_PROJECTION_MATRIX,
          gl -> gl.gluOrtho2D(-2, 3, -1, 5));
      assertSameMatrix(lib, inJava, GL.GL_PROJECTION, GL.GL_PROJECTION_MATRIX,
          gl -> gl.gluPickMatrix(100, 200, 5, 7, viewport));
      assertSameMatrix(lib, inJava, GL.GL_MODELVIEW, GL.GL_MODELVIEW_MATRIX,
          gl -> gl.gluLookAt(3, 4, 5, 0.5, -1, 0.25, 0, 1, 0));

      // Project and unproject with the matrices set above
      MemorySegment model = matrix(inJava, arena, GL.GL_MODELVIEW_MATRIX);
      inJava.glMatrixMode(GL.GL_PROJECTION);
      inJava.glLoadIdentity();
      inJava.gluPerspective(60, 1.5, 1, 50);
      MemorySegment projection = matrix(inJava, arena, GL.GL_PROJECTION_MATRIX);

      double[] expected = project(lib, arena, 0.3, -0.2, 0.7, model, projection, viewport, false);
      double[] actual = project(inJava, arena, 0.3, -0.2, 0.7, model, projection, viewport, false);
      Assert.assertArrayEquals(expected, actual, 1e-9);

      expected = project(lib, arena, 320, 240, 0.5, model, projection, viewport, true);
      actual = project(inJava, arena, 320, 240, 0.5, model, projection, viewport, true);
      Assert.assertArrayEquals(expected, actual, 1e-9);

      Assert.assertEquals(lib.gluErrorString(GL.GL_INVALID_ENUM).getString(0),
          inJava.gluErrorString(GL.GL_INVALID_ENUM).getString(0));
    } catch (UnsatisfiedLinkError | UnsupportedOperationException | IllegalArgumentException e) {
      Assume.assumeNoException("No GLU library", e);
    } finally {
      context.destroy();
    }
  }

  @Test
  public void gluFunctionsNotImplementedInJavaAreUnsupported() {
    GL gl = new GL_windows_egl(new GLFunctionLoader_egl());
    try {
      gl.gluNewTess();
      Assert.fail();
    } catch (UnsupportedOperationException e) {
      Assert.assertTrue(e.getMessage(), e.getMessage().startsWith("gluNewTess"));
    }
  }

  /**
   * The quadrics of Java draw the same primitives, vertices, normals and texture coordinates as the
   * GLU library, for every draw style, normals, orientation and texture setting : compared with the
   * feedback buffer, lit so that the colors depend on the normals.
   */
  @Test
  public void quadricsOfJavaDrawAsTheGLULibrary() {
    assumeReferenceGLU();
    EGLContext context = new EGLContext();
    context.init();
    try {
      GL lib = new PanamaEGLFactory().newGL();
      GL inJava = new GL_windows_egl(new GLFunctionLoader_egl());
      // Surfaceless : drawing needs a framebuffer, also in feedback mode
      FBO fbo = new PanamaEGLFactory().newFBO(W, H);
      fbo.prepare(lib);
      int[] styles = {GLU_quadrics.GLU_FILL, GLU_quadrics.GLU_LINE, GLU_quadrics.GLU_POINT,
          GLU_quadrics.GLU_SILHOUETTE};
      int[] normals = {GLU_quadrics.GLU_SMOOTH, GLU_quadrics.GLU_FLAT, GLU_quadrics.GLU_NONE};
      int[] orientations = {GLU_quadrics.GLU_OUTSIDE, GLU_quadrics.GLU_INSIDE};
      int compared = 0;

      for (int style : styles)
        for (int normal : normals)
          for (int orientation : orientations)
            for (byte texture = 0; texture <= 1; texture++)
              for (int shape = 0; shape < 5; shape++) {
                String name = "shape " + shape + ", style " + style + ", normals " + normal
                    + ", orientation " + orientation + ", texture " + texture;
                if (TRACE)
                  System.err.println("TestGL_windows_egl : " + name);
                float[] expected = feedback(lib, shape, style, normal, orientation, texture);
                float[] actual = feedback(inJava, shape, style, normal, orientation, texture);
                // The GLU of SGI uses uninitialized normals for flat normals of spheres and
                // cylinders in POINT and SILHOUETTE styles : the colors are not compared
                boolean undefinedNormals = normal == GLU_quadrics.GLU_FLAT && shape <= 1
                    && (style == GLU_quadrics.GLU_POINT || style == GLU_quadrics.GLU_SILHOUETTE);
                assertSameFeedback(name, expected, actual, !undefinedNormals);
                compared++;
              }
      Assert.assertEquals(4 * 3 * 2 * 2 * 5, compared);
    } catch (UnsatisfiedLinkError | IllegalArgumentException e) {
      Assume.assumeNoException("No GLU library", e);
    } finally {
      context.destroy();
    }
  }

  /** Print each quadric compared, with -Dpanamagl.test.trace=true. */
  static final boolean TRACE = Boolean.getBoolean("panamagl.test.trace");

  /** Vertices in GL_3D_COLOR_TEXTURE feedback : x y z, r g b a, s t r q. */
  static final int VERTEX = 11;

  /** Compare two feedback buffers, token by token : positions, texture coordinates, colors. */
  static void assertSameFeedback(String name, float[] expected, float[] actual, boolean colors) {
    Assert.assertEquals(name + " : feedback size", expected.length, actual.length);
    int i = 0;
    while (i < expected.length) {
      Assert.assertEquals(name + " : token at " + i, expected[i], actual[i], 0);
      int token = (int) expected[i++];
      int vertices;
      if (token == GL.GL_POLYGON_TOKEN) {
        Assert.assertEquals(name + " : polygon size at " + i, expected[i], actual[i], 0);
        vertices = (int) expected[i++];
      } else if (token == GL.GL_LINE_TOKEN || token == GL.GL_LINE_RESET_TOKEN) {
        vertices = 2;
      } else if (token == GL.GL_POINT_TOKEN) {
        vertices = 1;
      } else {
        throw new AssertionError(name + " : unexpected token " + token + " at " + (i - 1));
      }
      for (int v = 0; v < vertices; v++, i += VERTEX)
        for (int c = 0; c < VERTEX; c++)
          if (colors || c < 3 || c >= 7)
            Assert.assertEquals(name + " : vertex value " + c + " at " + i, expected[i + c],
                actual[i + c], c < 3 ? 2e-2f : 2e-3f);
    }
  }

  /** @return the feedback buffer of a quadric drawn with the given binding. */
  static float[] feedback(GL gl, int shape, int style, int normals, int orientation, byte texture) {
    int size = 1 << 20;
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment buffer = arena.allocate(java.lang.foreign.ValueLayout.JAVA_FLOAT, size);
      gl.glViewport(0, 0, 1000, 1000);
      gl.glMatrixMode(GL.GL_PROJECTION);
      gl.glLoadIdentity();
      gl.glOrtho(-2, 2, -2, 2, -10, 10);
      gl.glMatrixMode(GL.GL_MODELVIEW);
      gl.glLoadIdentity();
      gl.glRotatef(30, 1, 0.5f, 0.2f);
      gl.glEnable(GL.GL_LIGHTING);
      gl.glEnable(GL.GL_LIGHT0);
      gl.glEnable(GL.GL_NORMALIZE);
      gl.glNormal3f(0, 0, 1);
      gl.glTexCoord2f(0, 0);

      gl.glFeedbackBuffer(size, GL.GL_3D_COLOR_TEXTURE, buffer);
      gl.glRenderMode(GL.GL_FEEDBACK);

      MemorySegment q = gl.gluNewQuadric();
      gl.gluQuadricDrawStyle(q, style);
      gl.gluQuadricNormals(q, normals);
      gl.gluQuadricOrientation(q, orientation);
      gl.gluQuadricTexture(q, texture);
      switch (shape) {
        case 0 -> gl.gluSphere(q, 1.2, 12, 7);
        case 1 -> gl.gluCylinder(q, 0.8, 0.3, 1.5, 10, 3);
        case 2 -> gl.gluDisk(q, 0, 1, 9, 3);
        case 3 -> gl.gluDisk(q, 0.4, 1.1, 8, 2);
        default -> gl.gluPartialDisk(q, 0.2, 1, 7, 2, 30, 200);
      }
      gl.gluDeleteQuadric(q);

      int count = gl.glRenderMode(GL.GL_RENDER);
      gl.glDisable(GL.GL_LIGHTING);
      Assert.assertTrue("Feedback buffer overflow, or nothing drawn : " + count, count > 0);
      return buffer.asSlice(0, count * 4L).toArray(java.lang.foreign.ValueLayout.JAVA_FLOAT);
    }
  }

  static void assertSameMatrix(GL lib, GL inJava, int mode, int matrix, Consumer<GL> glu) {
    try (Arena arena = Arena.ofConfined()) {
      lib.glMatrixMode(mode);
      lib.glLoadIdentity();
      glu.accept(lib);
      double[] expected = matrix(lib, arena, matrix).toArray(JAVA_DOUBLE);

      inJava.glMatrixMode(mode);
      inJava.glLoadIdentity();
      glu.accept(inJava);
      double[] actual = matrix(inJava, arena, matrix).toArray(JAVA_DOUBLE);

      Assert.assertArrayEquals(expected, actual, 1e-6);
    }
  }

  static MemorySegment matrix(GL gl, Arena arena, int matrix) {
    MemorySegment m = arena.allocate(JAVA_DOUBLE, 16);
    gl.glGetDoublev(matrix, m);
    return m;
  }

  static double[] project(GL gl, Arena arena, double x, double y, double z, MemorySegment model,
      MemorySegment projection, MemorySegment viewport, boolean unproject) {
    MemorySegment out = arena.allocate(JAVA_DOUBLE, 3);
    int ok = unproject
        ? gl.gluUnProject(x, y, z, model, projection, viewport, out, out.asSlice(8), out.asSlice(16))
        : gl.gluProject(x, y, z, model, projection, viewport, out, out.asSlice(8), out.asSlice(16));
    Assert.assertEquals(GL.GL_TRUE, ok);
    return out.toArray(JAVA_DOUBLE);
  }
}
