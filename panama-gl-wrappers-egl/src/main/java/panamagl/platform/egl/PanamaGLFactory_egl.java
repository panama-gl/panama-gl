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

import panamagl.Debug;
import panamagl.factory.APanamaGLFactory;
import panamagl.offscreen.FBO;
import panamagl.offscreen.FBOReader;
import panamagl.offscreen.OffscreenRenderer;
import panamagl.opengl.AGL;
import panamagl.opengl.GL;
import panamagl.opengl.GLContext;
import panamagl.platform.Platform;
import panamagl.platform.egl.EGLLibraries.OS;
import panamagl.platform.linux.FBO_linux;
import panamagl.platform.linux.GL_linux;
import panamagl.platform.windows.FBO_windows;
import panamagl.platform.windows.GL_windows;

/**
 * The factory of {@link EGLContext}s, on Linux, macOS and Windows. It is never selected by the OS :
 * only by name, with <code>-Dpanamagl.factory=egl</code> or <code>PANAMAGL_FACTORY=egl</code> (see
 * {@link panamagl.factory.PanamaGLFactory#select()}), or created directly.
 *
 * <h2>GL bindings : chosen by ABI, not by OS</h2>
 *
 * The OpenGL functions are those of the library EGL is used with (see {@link EGLLibraries}), always
 * resolved by {@link GLFunctionLoader_egl}. The GL binding is the one generated for the C ABI of
 * that library :
 *
 * <ul>
 * <li>Linux and macOS : <code>GL_linux</code> and <code>FBO_linux</code>, generated from the headers
 * of Khronos with LP64 types. Mesa on macOS uses these headers too, not those of Apple, whose
 * <code>GLhandleARB</code> is a pointer : <code>GL_macOS</code> is the binding of the OpenGL
 * framework of Apple only (CGL).</li>
 * <li>Windows : <code>GL_windows</code> and <code>FBO_windows</code>, generated with the LLP64 types
 * of Windows (a C <code>long</code> has 32 bits), which the <code>opengl32.dll</code> of Mesa
 * exports.</li>
 * </ul>
 *
 * The module depends on the wrappers of the three OS, so that its jar alone runs on any of them, as
 * <code>panama-gl-wrappers-all</code>, which contains it.
 */
public class PanamaGLFactory_egl extends APanamaGLFactory {
  protected boolean debug = Debug.check(PanamaGLFactory_egl.class);

  protected EGLContext context;

  @Override
  public String getName() {
    return "egl";
  }

  /** Only used when requested by name : EGL never replaces the context API of the OS by default. */
  @Override
  public boolean isAutoSelected() {
    return false;
  }

  @Override
  public boolean matches(Platform platform) {
    return platform.isUnix() || platform.isMac() || platform.isWindows();
  }

  /** @return the binding of the ABI of the OpenGL library used with EGL, resolving with EGL. */
  @Override
  public GL newGL() {
    AGL gl = OS.current() == OS.WINDOWS ? new GL_windows() : new GL_linux();
    gl.setFunctionLoader(new GLFunctionLoader_egl());
    return gl;
  }

  @Override
  public GLContext newGLContext() {
    context = new EGLContext();
    context.init();
    Debug.debug(debug, "PanamaGLFactory_egl : " + context.getRenderer() + " / " + context.getVersion());
    return context;
  }

  @Override
  public FBO newFBO(int width, int height) {
    GLFunctionLoader_egl loader = new GLFunctionLoader_egl();
    return OS.current() == OS.WINDOWS ? new FBO_windows(width, height, loader)
        : new FBO_linux(width, height, loader);
  }

  @Override
  public OffscreenRenderer newOffscreenRenderer(FBOReader reader) {
    OffscreenRenderer_egl renderer = new OffscreenRenderer_egl(this, reader);
    if (getThreadRedirect() != null)
      renderer.setThreadRedirect(getThreadRedirect());
    return renderer;
  }

  /** @return the context created by {@link #newGLContext()}, or null. */
  public EGLContext getContext() {
    return context;
  }

  @Override
  public void destroyContext() {
    if (context != null)
      context.destroy();
  }
}
