package panamagl.platform.egl;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import panamagl.GLProfile;
import panamagl.factory.PanamaGLFactory;
import panamagl.offscreen.FBO;
import panamagl.opengl.AGL;
import panamagl.opengl.GL;
import panamagl.opengl.GLContext;
import panamagl.platform.natives.NativeBundle;

/**
 * Headless EGL context : lifecycle, function resolution through <code>eglGetProcAddress</code>,
 * OpenGL functions of glext (buffers, shaders), profiles, and rendering into a {@link FBO}.
 *
 * <p>These tests require no X display. They run on any EGL implementation, and on OpenGL over Vulkan
 * with :
 *
 * <pre>
 * LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=zink mvn test -pl panama-gl-wrappers-egl -Dtest=TestEGLContext
 * </pre>
 */
public class TestEGLContext {
  static final int W = 64;
  static final int H = 64;

  /**
   * EGL is required on Linux and on macOS (Mesa of Homebrew) : a missing or broken EGL fails these
   * tests, with the package to install. On Windows, they run with the Mesa of
   * <code>panama-gl-bindings-windows-mesa</code> when it is in the classpath, as in the tests of this
   * project.
   */
  @Before
  public void eglPlatform() {
    if (EGLLibraries.OS.current() == EGLLibraries.OS.WINDOWS)
      Assume.assumeTrue("Mesa for Windows not in the classpath", NativeBundle.exists("mesa-d3d12"));
  }

  static PanamaGLFactory_egl factory = new PanamaGLFactory_egl();

  /** @return a GL binding resolving its functions with EGL, for the ABI of the OS. */
  static GL newGL() {
    return factory.newGL();
  }

  /** Create and init an EGL context : fails if EGL is not available. */
  protected EGLContext newContext() {
    EGLContext context = new EGLContext();
    context.init();
    return context;
  }

  @Test
  public void lifecycle() {
    // When
    EGLContext context = newContext();

    // Then the context is current on this thread, without any surface
    Assert.assertTrue(context.isInitialized());
    Assert.assertTrue(context.isCurrent());
    Assert.assertNotNull(context.getPlatform());
    Assert.assertTrue(EGLContext.isUsed());

    String[] version = context.getEGLVersion().split("\\.");
    int major = Integer.parseInt(version[0]);
    int minor = Integer.parseInt(version[1]);
    Assert.assertTrue("EGL >= 1.4 : " + context.getEGLVersion(), major > 1 || minor >= 4);
    Assert.assertNotNull(context.getEGLVendor());
    Assert.assertTrue(context.getEGLClientAPIs(), context.getEGLClientAPIs().contains("OpenGL"));

    System.out.println("TestEGLContext : EGL " + context.getEGLVersion() + " ("
        + context.getEGLVendor() + ") on " + context.getPlatform() + " platform, "
        + context.getRenderer() + " / " + context.getVersion() + ", " + EGL.get().getLibrary());
    Assert.assertNotNull(context.getRenderer());
    Assert.assertNotNull(context.getVersion());

    // When releasing then making current again
    context.release();
    Assert.assertFalse(context.isCurrent());
    context.makeCurrent();
    Assert.assertTrue(context.isCurrent());

    // When destroying
    context.destroy();
    Assert.assertFalse(context.isInitialized());
    Assert.assertFalse(context.isCurrent());

    // Then destroying twice does nothing
    context.destroy();
  }

  @Test
  public void factoryIsSelectedByName() {
    String previous = System.getProperty(PanamaGLFactory.FACTORY_PROPERTY);
    try {
      // When requesting the EGL factory by name
      System.setProperty(PanamaGLFactory.FACTORY_PROPERTY, "egl");
      PanamaGLFactory selected = PanamaGLFactory.select();
      Assert.assertTrue(selected instanceof PanamaGLFactory_egl);
      Assert.assertEquals("egl", selected.getName());

      // When requesting none : the factory of the OS, never EGL
      System.clearProperty(PanamaGLFactory.FACTORY_PROPERTY);
      if (System.getenv(PanamaGLFactory.FACTORY_ENVIRONMENT) == null)
        Assert.assertFalse(PanamaGLFactory.select() instanceof PanamaGLFactory_egl);

      // When requesting an unknown factory : an explicit error
      System.setProperty(PanamaGLFactory.FACTORY_PROPERTY, "vulkan");
      try {
        PanamaGLFactory.select();
        Assert.fail();
      } catch (IllegalStateException e) {
        Assert.assertTrue(e.getMessage(), e.getMessage().contains("egl"));
      }
    } finally {
      if (previous == null)
        System.clearProperty(PanamaGLFactory.FACTORY_PROPERTY);
      else
        System.setProperty(PanamaGLFactory.FACTORY_PROPERTY, previous);
    }
  }

  @Test
  public void factoryCreatesEGLContext() {
    PanamaGLFactory_egl factory = new PanamaGLFactory_egl();
    GLContext context = factory.newGLContext();

    // Then
    Assert.assertTrue(context instanceof EGLContext);
    Assert.assertSame(context, factory.getContext());

    GL gl = factory.newGL();
    GLProfile profile = new GLProfile(gl);
    Assert.assertNotNull(profile.getVersion());
    Assert.assertNotNull(profile.getRenderer());
    System.out.println("TestEGLContext : " + profile.getVersion() + " / " + profile.getRenderer());

    factory.destroyContext();
    Assert.assertFalse(context.isInitialized());
  }

  @Test
  public void functionsAreResolvedByEGL() {
    EGLContext context = newContext();
    try {
      AGL gl = (AGL) newGL();
      Assert.assertTrue(gl.getFunctionLoader() instanceof GLFunctionLoader_egl);
      GLFunctionLoader_egl loader = (GLFunctionLoader_egl) gl.getFunctionLoader();

      // Then the loader resolves with EGL, core and extension functions alike
      Assert.assertNotEquals(0, loader.getProcAddress("glGenFramebuffers").address());
      Assert.assertNotEquals(0, loader.getProcAddress("glCreateShader").address());
      Assert.assertNotEquals(0, loader.getProcAddress("glGenVertexArrays").address());
    } finally {
      context.destroy();
    }
  }

  @Test
  public void vertexBufferObjects() {
    EGLContext context = newContext();

    try (Arena arena = Arena.ofConfined()) {
      GL gl = newGL();

      // When generating and filling a buffer
      MemorySegment ids = arena.allocate(ValueLayout.JAVA_INT);
      gl.glGenBuffers(1, ids);
      int id = ids.get(ValueLayout.JAVA_INT, 0);
      Assert.assertTrue(id > 0);

      float[] vertices = {0, 0, 0, 1, 0, 0, 0, 1, 0};
      MemorySegment data = arena.allocateFrom(ValueLayout.JAVA_FLOAT, vertices);
      gl.glBindBuffer(GL.GL_ARRAY_BUFFER, id);
      gl.glBufferData(GL.GL_ARRAY_BUFFER, data.byteSize(), data, GL.GL_STATIC_DRAW);

      // Then the buffer has the expected size
      MemorySegment size = arena.allocate(ValueLayout.JAVA_INT);
      gl.glGetBufferParameteriv(GL.GL_ARRAY_BUFFER, GL.GL_BUFFER_SIZE, size);
      Assert.assertEquals(vertices.length * Float.BYTES, size.get(ValueLayout.JAVA_INT, 0));
      Assert.assertEquals(1, gl.glIsBuffer(id));

      // When deleting the buffer
      gl.glBindBuffer(GL.GL_ARRAY_BUFFER, 0);
      gl.glDeleteBuffers(1, ids);

      // Then
      Assert.assertEquals(0, gl.glIsBuffer(id));
      Assert.assertEquals(GL.GL_NO_ERROR, gl.glGetError());
    } finally {
      context.destroy();
    }
  }

  @Test
  public void shaders() {
    EGLContext context = newContext();

    try (Arena arena = Arena.ofConfined()) {
      GL gl = newGL();

      int vertex = compile(gl, arena, GL.GL_VERTEX_SHADER,
          "#version 110\n uniform float scale; void main() { gl_Position = gl_Vertex * scale; }");
      int fragment = compile(gl, arena, GL.GL_FRAGMENT_SHADER,
          "#version 110\n void main() { gl_FragColor = vec4(1.0, 0.0, 0.0, 1.0); }");

      int program = gl.glCreateProgram();
      gl.glAttachShader(program, vertex);
      gl.glAttachShader(program, fragment);
      gl.glLinkProgram(program);

      MemorySegment status = arena.allocate(ValueLayout.JAVA_INT);
      gl.glGetProgramiv(program, GL.GL_LINK_STATUS, status);
      Assert.assertEquals(GL.GL_TRUE, status.get(ValueLayout.JAVA_INT, 0));

      gl.glUseProgram(program);
      int scale = gl.glGetUniformLocation(program, arena.allocateFrom("scale"));
      gl.glUniform1f(scale, 2f);
      Assert.assertTrue(scale >= 0);
      Assert.assertEquals(GL.GL_NO_ERROR, gl.glGetError());

      gl.glUseProgram(0);
      gl.glDeleteProgram(program);
      gl.glDeleteShader(vertex);
      gl.glDeleteShader(fragment);
    } finally {
      context.destroy();
    }
  }

  @Test
  public void compatibilityProfileByDefault_coreProfileOnRequest() {
    // Given the default context
    EGLContext compat = newContext();
    GL gl = newGL();
    String compatVersion = new GLProfile(gl).getVersion();
    compat.destroy();

    // Then it is not a core profile : immediate mode is available
    Assert.assertFalse(compatVersion, compatVersion.contains("Core"));

    // When requesting a core profile
    EGLContext core = new EGLContext();
    core.setCoreProfile(3, 3);
    try {
      core.init();
    } catch (IllegalStateException e) {
      Assume.assumeNoException("No OpenGL 3.3 core profile", e);
    }
    try {
      String coreVersion = new GLProfile(newGL()).getVersion();
      Assert.assertTrue(core.isCoreProfile());
      Assert.assertTrue(coreVersion, coreVersion.contains("Core"));
    } finally {
      core.destroy();
    }
  }

  @Test
  public void destroyingAContextKeepsTheOthersUsable() {
    // Given two contexts, e.g. of two canvases
    EGLContext first = newContext();
    EGLContext second = newContext();

    // When destroying the second one
    second.destroy();

    // Then the first one can still render
    first.makeCurrent();
    GL gl = newGL();
    FBO fbo = factory.newFBO(W, H);
    fbo.prepare(gl);
    gl.glClearColor(0, 0, 0, 1);
    gl.glClear(GL.GL_COLOR_BUFFER_BIT);
    Assert.assertEquals(GL.GL_NO_ERROR, gl.glGetError());
    fbo.release(gl);
    first.destroy();
  }

  @Test
  public void surfacelessContextHasNoDefaultFramebuffer() {
    EGLContext context = newContext();
    Assume.assumeTrue("Display without surfaceless platform",
        EGLContext.Platform.SURFACELESS.equals(context.getPlatform()));

    try {
      GL gl = newGL();

      // When drawing without binding a FBO
      gl.glClear(GL.GL_COLOR_BUFFER_BIT);

      // Then the default framebuffer is incomplete : PanamaGL must render in a FBO
      Assert.assertEquals(GL.GL_INVALID_FRAMEBUFFER_OPERATION, gl.glGetError());
    } finally {
      context.destroy();
    }
  }

  @Test
  public void renderImmediateModeInFBO() {
    PanamaGLFactory_egl factory = new PanamaGLFactory_egl();
    factory.newGLContext();

    GL gl = factory.newGL();

    // When rendering a red triangle with immediate mode in a FBO
    FBO fbo = factory.newFBO(W, H);
    fbo.prepare(gl);

    gl.glViewport(0, 0, W, H);
    gl.glClearColor(1, 1, 1, 1);
    gl.glClear(GL.GL_COLOR_BUFFER_BIT | GL.GL_DEPTH_BUFFER_BIT);

    gl.glMatrixMode(GL.GL_PROJECTION);
    gl.glLoadIdentity();
    gl.glOrtho(-1, 1, -1, 1, -1, 1);
    gl.glMatrixMode(GL.GL_MODELVIEW);
    gl.glLoadIdentity();

    gl.glBegin(GL.GL_TRIANGLES);
    gl.glColor3f(1, 0, 0);
    gl.glVertex3f(-1, -1, 0);
    gl.glVertex3f(1, -1, 0);
    gl.glVertex3f(0, 1, 0);
    gl.glEnd();

    MemorySegment pixels = fbo.readPixels(gl);

    // Then the center is red and the top left corner is the white background (BGRA)
    Assert.assertArrayEquals(new int[] {0, 0, 255, 255}, bgra(pixels, W / 2, H / 3));
    Assert.assertArrayEquals(new int[] {255, 255, 255, 255}, bgra(pixels, 1, H - 2));

    fbo.release(gl);
    factory.destroyContext();
  }

  protected int compile(GL gl, Arena arena, int type, String source) {
    int shader = gl.glCreateShader(type);
    Assert.assertTrue(shader > 0);

    MemorySegment sources = arena.allocate(ValueLayout.ADDRESS);
    sources.set(ValueLayout.ADDRESS, 0, arena.allocateFrom(source));
    gl.glShaderSource(shader, 1, sources, MemorySegment.NULL);
    gl.glCompileShader(shader);

    MemorySegment status = arena.allocate(ValueLayout.JAVA_INT);
    gl.glGetShaderiv(shader, GL.GL_COMPILE_STATUS, status);
    Assert.assertEquals(GL.GL_TRUE, status.get(ValueLayout.JAVA_INT, 0));
    return shader;
  }

  static int[] bgra(MemorySegment pixels, int x, int y) {
    long i = ((long) y * W + x) * 4;
    int[] p = new int[4];
    for (int c = 0; c < 4; c++)
      p[c] = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, i + c));
    return p;
  }
}
