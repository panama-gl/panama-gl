#!/usr/bin/env python3
"""
Generate GL_windows_egl.java : the Windows GL binding (GL_windows, LLP64 types) whose OpenGL 1.x
functions are resolved by eglGetProcAddress instead of being linked to opengl32.dll.

Why : the Mesa builds for Windows (panama-gl-bindings-windows-mesa) are monolithic. libEGL.dll and
opengl32.dll each contain their own copy of Mesa, and an OpenGL function of opengl32.dll does not
see the context made current by libEGL.dll : glGetString returns NULL, glClear does nothing. Every
OpenGL function must come from libEGL.dll, which resolves them all (EGL_KHR_get_all_proc_addresses).

GL_windows calls the OpenGL 1.x and GLU functions with gl_h, linked to opengl32.dll and glu32.dll (the
GLUT functions, linked to freeglut, are not overridden) ; the later functions
already go through the GLFunctionLoader. GL_windows_egl overrides each method calling gl_h :
- glXxx : a downcall to the address given by the GLFunctionLoader, resolved at the first call ;
- gluXxx : glu32.dll draws with opengl32.dll, so the GLU functions used to set the matrices
  (gluPerspective, gluLookAt, gluOrtho2D, gluPickMatrix, gluProject, gluUnProject, gluErrorString,
  gluGetString) are implemented in Java (GLU_java), as the quadrics (GLU_quadrics : spheres,
  cylinders, disks), the others (NURBS, tessellation, mipmaps) throw UnsupportedOperationException.

Usage, from the root of panama-gl, after regenerating GL_windows :
    python3 panama-gl-wrappers-egl/generate_GL_windows_egl.py
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "panama-gl-wrappers-windows/src/generated/java/panamagl/platform/windows/GL_windows.java"
TARGET = ROOT / "panama-gl-wrappers-egl/src/main/java/panamagl/platform/egl/GL_windows_egl.java"

LAYOUTS = {
    "int": "JAVA_INT",
    "float": "JAVA_FLOAT",
    "double": "JAVA_DOUBLE",
    "short": "JAVA_SHORT",
    "byte": "JAVA_BYTE",
    "long": "JAVA_LONG",
    "MemorySegment": "POINTER",
}

# The GLU functions implemented in Java : by GLU_java (matrices, strings), by GLU_quadrics, with
# (True) or without (False) the GL drawing
GLU_JAVA = {"gluPerspective", "gluLookAt", "gluOrtho2D", "gluPickMatrix", "gluProject",
            "gluUnProject", "gluErrorString", "gluGetString"}
GLU_QUADRICS = {"gluSphere": True, "gluCylinder": True, "gluDisk": True, "gluPartialDisk": True,
                "gluNewQuadric": False, "gluDeleteQuadric": False, "gluQuadricNormals": False,
                "gluQuadricDrawStyle": False, "gluQuadricOrientation": False,
                "gluQuadricTexture": False, "gluQuadricCallback": False}

METHOD = re.compile(
    r"  public (\w+) (\w+)\(([^)]*)\) \{\s*(return )?gl_h\.(\w+)\(([^)]*)\);\s*\}", re.S)


def parse(source):
    methods = []
    for m in METHOD.finditer(source):
        ret, name, params, _, native, _ = m.groups()
        if name.startswith("glut"):
            continue  # linked to freeglut, some in comments
        params = [p.split() for p in " ".join(params.split()).split(",") if p.strip()]
        for t, _ in params:
            if t not in LAYOUTS:
                raise SystemExit(f"{name} : unsupported parameter type {t}")
        if ret != "void" and ret not in LAYOUTS:
            raise SystemExit(f"{name} : unsupported return type {ret}")
        if native != name:
            raise SystemExit(f"{name} calls gl_h.{native}")
        methods.append((ret, name, params))
    return methods


def signature(ret, name, params):
    return f"public {ret} {name}({', '.join(t + ' ' + n for t, n in params)})"


def gl_method(ret, name, params):
    layouts = ", ".join(LAYOUTS[t] for t, _ in params)
    if ret == "void":
        descriptor = f"FunctionDescriptor.ofVoid({layouts})"
    else:
        descriptor = f"FunctionDescriptor.of({LAYOUTS[ret]}{', ' if layouts else ''}{layouts})"
    args = ", ".join(n for _, n in params)
    call = f"handle$.invokeExact({args})" if ret == "void" else f"return ({ret}) handle$.invokeExact({args})"
    return f"""  private MethodHandle {name}_;

  @Override
  {signature(ret, name, params)} {{
    MethodHandle handle$ = {name}_;
    if (handle$ == null)
      {name}_ = handle$ = resolve("{name}", {descriptor});
    try {{
      {call};
    }} catch (Throwable error$) {{
      throw rethrow(error$);
    }}
  }}
"""


def glu_method(ret, name, params):
    args = ", ".join(n for _, n in params)
    if name in GLU_JAVA or GLU_QUADRICS.get(name):
        owner = "GLU_java" if name in GLU_JAVA else "GLU_quadrics"
        call = f"{owner}.{name}(this{', ' if args else ''}{args})"
        body = f"{call};" if ret == "void" else f"return {call};"
    elif name in GLU_QUADRICS:
        call = f"GLU_quadrics.{name}({args})"
        body = f"{call};" if ret == "void" else f"return {call};"
    else:
        body = f"throw GLU_java.unsupported(\"{name}\");"
    return f"""  @Override
  {signature(ret, name, params)} {{
    {body}
  }}
"""


def generate(methods):
    gl = [m for m in methods if not m[1].startswith("glu")]
    glu = [m for m in methods if m[1].startswith("glu")]
    body = "\n".join(gl_method(*m) for m in gl) + "\n" + "\n".join(glu_method(*m) for m in glu)
    return f"""/*******************************************************************************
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

// GENERATED by panama-gl-wrappers-egl/generate_GL_windows_egl.py from GL_windows : do not edit.

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;
import java.lang.foreign.AddressLayout;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import panamagl.opengl.GLFunctionLoader;
import panamagl.platform.windows.GL_windows;

/**
 * The GL binding of Windows (LLP64 types, as {{@link GL_windows}}) for an {{@link EGLContext}} :
 * every OpenGL function is resolved by the {{@link GLFunctionLoader}} (<code>eglGetProcAddress</code>),
 * none is linked to <code>opengl32.dll</code>.
 *
 * <p>The Mesa builds for Windows are monolithic : <code>libEGL.dll</code> and
 * <code>opengl32.dll</code> each contain their own copy of Mesa, and a function of
 * <code>opengl32.dll</code> does not see the context made current by <code>libEGL.dll</code>.
 *
 * <p>GLU : <code>glu32.dll</code> draws with <code>opengl32.dll</code>. The GLU functions setting
 * the matrices ({{@link GLU_java}}) and the quadrics ({{@link GLU_quadrics}}) are implemented in
 * Java, the others (NURBS, tessellation, mipmaps) throw an {{@link UnsupportedOperationException}}.
 */
public class GL_windows_egl extends GL_windows {{
  private static final Linker LINKER = Linker.nativeLinker();

  /** The pointers returned, e.g. by glGetString, can be read up to their end. */
  private static final AddressLayout POINTER =
      ValueLayout.ADDRESS.withTargetLayout(MemoryLayout.sequenceLayout(Long.MAX_VALUE, JAVA_BYTE));

  public GL_windows_egl(GLFunctionLoader loader) {{
    setFunctionLoader(loader);
  }}

  /** @return the downcall to the function, resolved by the function loader. */
  protected MethodHandle resolve(String function, FunctionDescriptor descriptor) {{
    MemorySegment address = getFunctionLoader().getProcAddress(function);
    if (address == null || address.address() == 0)
      throw new UnsupportedOperationException(function + " is not resolved by " + getFunctionLoader());
    return LINKER.downcallHandle(address, descriptor);
  }}

  static RuntimeException rethrow(Throwable t) {{
    if (t instanceof RuntimeException r)
      return r;
    if (t instanceof Error e)
      throw e;
    return new IllegalStateException(t);
  }}

{body}}}
"""


def main():
    methods = parse(SOURCE.read_text())
    if len(methods) < 350:
        raise SystemExit(f"Only {len(methods)} methods calling gl_h found in {SOURCE}")
    TARGET.write_text(generate(methods))
    print(f"{TARGET.relative_to(ROOT)} : {len(methods)} methods")


if __name__ == "__main__":
    sys.exit(main())
