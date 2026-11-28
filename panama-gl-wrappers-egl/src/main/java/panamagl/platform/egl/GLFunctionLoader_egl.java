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

import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import panamagl.opengl.GLFunctionLoader;

/**
 * Resolve OpenGL functions with <code>eglGetProcAddress</code>, for the GL bindings and FBOs used
 * with an {@link EGLContext}, on every OS.
 *
 * <p>Mesa resolves every OpenGL function, core ones included
 * (<code>EGL_KHR_get_all_proc_addresses</code>). Other EGL implementations may only resolve
 * extensions : a function they do not resolve is then looked up among the symbols of the OpenGL
 * library loaded (<code>SymbolLookup.loaderLookup()</code>), e.g. the OpenGL 1.1 functions of
 * <code>opengl32.dll</code>.
 *
 * <p><img src="doc-files/egl-gl-glext.svg" alt="EGL, GL and GLEXT in PanamaGL" style="max-width:100%"/>
 */
public class GLFunctionLoader_egl implements GLFunctionLoader {
  @Override
  public MemorySegment getProcAddress(String function) {
    MemorySegment address = EGL.get().procAddress(function);
    if (address.address() != 0)
      return address;
    return SymbolLookup.loaderLookup().find(function).orElse(MemorySegment.NULL);
  }
}
