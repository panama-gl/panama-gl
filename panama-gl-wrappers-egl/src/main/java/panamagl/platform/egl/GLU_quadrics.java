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

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import panamagl.opengl.GL;

/**
 * The quadrics of GLU in Java : spheres, cylinders and disks, drawn with the same primitives,
 * vertices, normals and texture coordinates as the GLU of SGI used by Mesa (<code>quad.c</code>),
 * for the contexts that the GLU library of the OS cannot draw with (see {@link GL_windows_egl}).
 *
 * <p>One difference : with flat normals, in POINT and SILHOUETTE styles, the GLU of SGI reads
 * normals it did not compute (uninitialized memory) ; they are the smooth normals here.
 *
 * <p>A quadric is a native address, as for the GLU library, mapped to its state in Java. Errors
 * (an invalid value) draw nothing, as GLU does : the error callback is not called.
 */
public final class GLU_quadrics {
  public static final int GLU_SMOOTH = 100000;
  public static final int GLU_FLAT = 100001;
  public static final int GLU_NONE = 100002;
  public static final int GLU_POINT = 100010;
  public static final int GLU_LINE = 100011;
  public static final int GLU_FILL = 100012;
  public static final int GLU_SILHOUETTE = 100013;
  public static final int GLU_OUTSIDE = 100020;
  public static final int GLU_INSIDE = 100021;

  static final int CACHE_SIZE = 240;
  static final double PI = Math.PI;

  /** The state of a quadric, as GLUquadric. */
  static final class Quadric {
    final Arena arena = Arena.ofShared();
    int normals = GLU_SMOOTH;
    boolean textureCoords = false;
    int orientation = GLU_OUTSIDE;
    int drawStyle = GLU_FILL;
  }

  static final Map<Long, Quadric> QUADRICS = new ConcurrentHashMap<>();

  private GLU_quadrics() {}

  public static MemorySegment gluNewQuadric() {
    Quadric q = new Quadric();
    MemorySegment address = q.arena.allocate(8);
    QUADRICS.put(address.address(), q);
    return address;
  }

  public static void gluDeleteQuadric(MemorySegment quadric) {
    Quadric q = QUADRICS.remove(quadric.address());
    if (q != null)
      q.arena.close();
  }

  static Quadric quadric(MemorySegment quadric) {
    Quadric q = QUADRICS.get(quadric.address());
    if (q == null)
      throw new IllegalArgumentException("Not a quadric of gluNewQuadric : " + quadric);
    return q;
  }

  public static void gluQuadricNormals(MemorySegment quadric, int normals) {
    if (normals == GLU_SMOOTH || normals == GLU_FLAT || normals == GLU_NONE)
      quadric(quadric).normals = normals;
  }

  public static void gluQuadricDrawStyle(MemorySegment quadric, int drawStyle) {
    if (drawStyle == GLU_POINT || drawStyle == GLU_LINE || drawStyle == GLU_FILL
        || drawStyle == GLU_SILHOUETTE)
      quadric(quadric).drawStyle = drawStyle;
  }

  public static void gluQuadricOrientation(MemorySegment quadric, int orientation) {
    if (orientation == GLU_OUTSIDE || orientation == GLU_INSIDE)
      quadric(quadric).orientation = orientation;
  }

  public static void gluQuadricTexture(MemorySegment quadric, byte textureCoords) {
    quadric(quadric).textureCoords = textureCoords != 0;
  }

  /** The error callback is not supported : errors draw nothing. */
  public static void gluQuadricCallback(MemorySegment quadric, int which, MemorySegment callback) {
    quadric(quadric);
  }

  static float sin(double angle) {
    return (float) Math.sin((float) angle);
  }

  static float cos(double angle) {
    return (float) Math.cos((float) angle);
  }

  public static void gluCylinder(GL gl, MemorySegment quadric, double baseRadius, double topRadius,
      double height, int slices, int stacks) {
    Quadric q = quadric(quadric);
    if (slices >= CACHE_SIZE)
      slices = CACHE_SIZE - 1;
    if (slices < 2 || stacks < 1 || baseRadius < 0 || topRadius < 0 || height < 0)
      return;

    float deltaRadius = (float) (baseRadius - topRadius);
    float length = (float) Math.sqrt(deltaRadius * deltaRadius + height * height);
    if (length == 0)
      return;

    float[] sinCache = new float[CACHE_SIZE], cosCache = new float[CACHE_SIZE];
    float[] sinCache2 = new float[CACHE_SIZE], cosCache2 = new float[CACHE_SIZE];
    float[] sinCache3 = new float[CACHE_SIZE], cosCache3 = new float[CACHE_SIZE];

    // The GLU of SGI only computes the normals at the vertices (cache 2) for flat normals in LINE
    // style, but uses them in POINT and SILHOUETTE styles too, uninitialized : computed here
    boolean needCache2 = q.normals == GLU_SMOOTH || q.normals == GLU_FLAT;
    boolean needCache3 = q.normals == GLU_FLAT && q.drawStyle != GLU_POINT;
    float zNormal = deltaRadius / length;
    float xyNormalRatio = (float) (height / length);
    float sign = q.orientation == GLU_OUTSIDE ? 1 : -1;

    for (int i = 0; i < slices; i++) {
      float angle = (float) (2 * PI * i / slices);
      if (needCache2) {
        sinCache2[i] = sign * xyNormalRatio * sin(angle);
        cosCache2[i] = sign * xyNormalRatio * cos(angle);
      }
      sinCache[i] = sin(angle);
      cosCache[i] = cos(angle);
    }
    if (needCache3) {
      for (int i = 0; i < slices; i++) {
        float angle = (float) (2 * PI * (i - 0.5) / slices);
        sinCache3[i] = sign * xyNormalRatio * sin(angle);
        cosCache3[i] = sign * xyNormalRatio * cos(angle);
      }
    }
    sinCache[slices] = sinCache[0];
    cosCache[slices] = cosCache[0];
    sinCache2[slices] = sinCache2[0];
    cosCache2[slices] = cosCache2[0];
    sinCache3[slices] = sinCache3[0];
    cosCache3[slices] = cosCache3[0];

    boolean outside = q.orientation == GLU_OUTSIDE;
    boolean tex = q.textureCoords;

    switch (q.drawStyle) {
      case GLU_FILL -> {
        for (int j = 0; j < stacks; j++) {
          float zLow = (float) (j * height / stacks);
          float zHigh = (float) ((j + 1) * height / stacks);
          float radiusLow = (float) (baseRadius - deltaRadius * ((float) j / stacks));
          float radiusHigh = (float) (baseRadius - deltaRadius * ((float) (j + 1) / stacks));

          gl.glBegin(GL.GL_QUAD_STRIP);
          for (int i = 0; i <= slices; i++) {
            if (q.normals == GLU_FLAT)
              gl.glNormal3f(sinCache3[i], cosCache3[i], zNormal);
            else if (q.normals == GLU_SMOOTH)
              gl.glNormal3f(sinCache2[i], cosCache2[i], zNormal);
            if (outside) {
              if (tex)
                gl.glTexCoord2f(1 - (float) i / slices, (float) j / stacks);
              gl.glVertex3f(radiusLow * sinCache[i], radiusLow * cosCache[i], zLow);
              if (tex)
                gl.glTexCoord2f(1 - (float) i / slices, (float) (j + 1) / stacks);
              gl.glVertex3f(radiusHigh * sinCache[i], radiusHigh * cosCache[i], zHigh);
            } else {
              if (tex)
                gl.glTexCoord2f(1 - (float) i / slices, (float) (j + 1) / stacks);
              gl.glVertex3f(radiusHigh * sinCache[i], radiusHigh * cosCache[i], zHigh);
              if (tex)
                gl.glTexCoord2f(1 - (float) i / slices, (float) j / stacks);
              gl.glVertex3f(radiusLow * sinCache[i], radiusLow * cosCache[i], zLow);
            }
          }
          gl.glEnd();
        }
      }
      case GLU_POINT -> {
        gl.glBegin(GL.GL_POINTS);
        for (int i = 0; i < slices; i++) {
          if (q.normals == GLU_FLAT || q.normals == GLU_SMOOTH)
            gl.glNormal3f(sinCache2[i], cosCache2[i], zNormal);
          for (int j = 0; j <= stacks; j++) {
            float zLow = (float) (j * height / stacks);
            float radiusLow = (float) (baseRadius - deltaRadius * ((float) j / stacks));
            if (tex)
              gl.glTexCoord2f(1 - (float) i / slices, (float) j / stacks);
            gl.glVertex3f(radiusLow * sinCache[i], radiusLow * cosCache[i], zLow);
          }
        }
        gl.glEnd();
      }
      case GLU_LINE, GLU_SILHOUETTE -> {
        if (q.drawStyle == GLU_LINE)
          for (int j = 1; j < stacks; j++)
            cylinderLoop(gl, q, j, baseRadius, deltaRadius, height, slices, stacks, zNormal,
                sinCache, cosCache, sinCache2, cosCache2, sinCache3, cosCache3);
        for (int j = 0; j <= stacks; j += stacks)
          cylinderLoop(gl, q, j, baseRadius, deltaRadius, height, slices, stacks, zNormal,
              sinCache, cosCache, sinCache2, cosCache2, sinCache3, cosCache3);
        for (int i = 0; i < slices; i++) {
          if (q.normals == GLU_FLAT || q.normals == GLU_SMOOTH)
            gl.glNormal3f(sinCache2[i], cosCache2[i], 0);
          gl.glBegin(GL.GL_LINE_STRIP);
          for (int j = 0; j <= stacks; j++) {
            float zLow = (float) (j * height / stacks);
            float radiusLow = (float) (baseRadius - deltaRadius * ((float) j / stacks));
            if (tex)
              gl.glTexCoord2f(1 - (float) i / slices, (float) j / stacks);
            gl.glVertex3f(radiusLow * sinCache[i], radiusLow * cosCache[i], zLow);
          }
          gl.glEnd();
        }
      }
      default -> {
      }
    }
  }

  static void cylinderLoop(GL gl, Quadric q, int j, double baseRadius, float deltaRadius,
      double height, int slices, int stacks, float zNormal, float[] sinCache, float[] cosCache,
      float[] sinCache2, float[] cosCache2, float[] sinCache3, float[] cosCache3) {
    float zLow = (float) (j * height / stacks);
    float radiusLow = (float) (baseRadius - deltaRadius * ((float) j / stacks));
    gl.glBegin(GL.GL_LINE_STRIP);
    for (int i = 0; i <= slices; i++) {
      if (q.normals == GLU_FLAT)
        gl.glNormal3f(sinCache3[i], cosCache3[i], zNormal);
      else if (q.normals == GLU_SMOOTH)
        gl.glNormal3f(sinCache2[i], cosCache2[i], zNormal);
      if (q.textureCoords)
        gl.glTexCoord2f(1 - (float) i / slices, (float) j / stacks);
      gl.glVertex3f(radiusLow * sinCache[i], radiusLow * cosCache[i], zLow);
    }
    gl.glEnd();
  }

  public static void gluDisk(GL gl, MemorySegment quadric, double innerRadius, double outerRadius,
      int slices, int loops) {
    gluPartialDisk(gl, quadric, innerRadius, outerRadius, slices, loops, 0, 360);
  }

  public static void gluPartialDisk(GL gl, MemorySegment quadric, double innerRadius,
      double outerRadius, int slices, int loops, double startAngle, double sweepAngle) {
    Quadric q = quadric(quadric);
    if (slices >= CACHE_SIZE)
      slices = CACHE_SIZE - 1;
    if (slices < 2 || loops < 1 || outerRadius <= 0 || innerRadius < 0 || innerRadius > outerRadius)
      return;

    if (sweepAngle < -360)
      sweepAngle = 360;
    if (sweepAngle > 360)
      sweepAngle = 360;
    if (sweepAngle < 0) {
      startAngle += sweepAngle;
      sweepAngle = -sweepAngle;
    }
    int slices2 = sweepAngle == 360 ? slices : slices + 1;
    float deltaRadius = (float) (outerRadius - innerRadius);

    float[] sinCache = new float[CACHE_SIZE], cosCache = new float[CACHE_SIZE];
    float angleOffset = (float) (startAngle / 180 * PI);
    for (int i = 0; i <= slices; i++) {
      float angle = (float) (angleOffset + ((PI * sweepAngle) / 180) * i / slices);
      sinCache[i] = sin(angle);
      cosCache[i] = cos(angle);
    }
    if (sweepAngle == 360) {
      sinCache[slices] = sinCache[0];
      cosCache[slices] = cosCache[0];
    }

    if (q.normals == GLU_FLAT || q.normals == GLU_SMOOTH)
      gl.glNormal3f(0, 0, q.orientation == GLU_OUTSIDE ? 1 : -1);

    boolean outside = q.orientation == GLU_OUTSIDE;
    boolean tex = q.textureCoords;

    switch (q.drawStyle) {
      case GLU_FILL -> {
        int finish;
        if (innerRadius == 0) {
          finish = loops - 1;
          gl.glBegin(GL.GL_TRIANGLE_FAN);
          if (tex)
            gl.glTexCoord2f(0.5f, 0.5f);
          gl.glVertex3f(0, 0, 0);
          float radiusLow = (float) (outerRadius - deltaRadius * ((float) (loops - 1) / loops));
          float texLow = tex ? (float) (radiusLow / outerRadius / 2) : 0;
          for (int k = 0; k <= slices; k++) {
            int i = outside ? slices - k : k;
            if (tex)
              gl.glTexCoord2f(texLow * sinCache[i] + 0.5f, texLow * cosCache[i] + 0.5f);
            gl.glVertex3f(radiusLow * sinCache[i], radiusLow * cosCache[i], 0);
          }
          gl.glEnd();
        } else {
          finish = loops;
        }
        for (int j = 0; j < finish; j++) {
          float radiusLow = (float) (outerRadius - deltaRadius * ((float) j / loops));
          float radiusHigh = (float) (outerRadius - deltaRadius * ((float) (j + 1) / loops));
          float texLow = tex ? (float) (radiusLow / outerRadius / 2) : 0;
          float texHigh = tex ? (float) (radiusHigh / outerRadius / 2) : 0;

          gl.glBegin(GL.GL_QUAD_STRIP);
          for (int i = 0; i <= slices; i++) {
            float r1 = outside ? radiusLow : radiusHigh, t1 = outside ? texLow : texHigh;
            float r2 = outside ? radiusHigh : radiusLow, t2 = outside ? texHigh : texLow;
            if (tex)
              gl.glTexCoord2f(t1 * sinCache[i] + 0.5f, t1 * cosCache[i] + 0.5f);
            gl.glVertex3f(r1 * sinCache[i], r1 * cosCache[i], 0);
            if (tex)
              gl.glTexCoord2f(t2 * sinCache[i] + 0.5f, t2 * cosCache[i] + 0.5f);
            gl.glVertex3f(r2 * sinCache[i], r2 * cosCache[i], 0);
          }
          gl.glEnd();
        }
      }
      case GLU_POINT -> {
        gl.glBegin(GL.GL_POINTS);
        for (int i = 0; i < slices2; i++)
          for (int j = 0; j <= loops; j++)
            diskVertex(gl, tex, outerRadius, deltaRadius, j, loops, sinCache[i], cosCache[i]);
        gl.glEnd();
      }
      case GLU_LINE -> {
        if (innerRadius == outerRadius) {
          gl.glBegin(GL.GL_LINE_STRIP);
          for (int i = 0; i <= slices; i++) {
            if (tex)
              gl.glTexCoord2f(sinCache[i] / 2 + 0.5f, cosCache[i] / 2 + 0.5f);
            gl.glVertex3f((float) innerRadius * sinCache[i], (float) innerRadius * cosCache[i], 0);
          }
          gl.glEnd();
          break;
        }
        for (int j = 0; j <= loops; j++)
          diskLoop(gl, tex, outerRadius, deltaRadius, j, loops, slices, sinCache, cosCache);
        for (int i = 0; i < slices2; i++) {
          gl.glBegin(GL.GL_LINE_STRIP);
          for (int j = 0; j <= loops; j++)
            diskVertex(gl, tex, outerRadius, deltaRadius, j, loops, sinCache[i], cosCache[i]);
          gl.glEnd();
        }
      }
      case GLU_SILHOUETTE -> {
        if (sweepAngle < 360) {
          for (int i = 0; i <= slices; i += slices) {
            gl.glBegin(GL.GL_LINE_STRIP);
            for (int j = 0; j <= loops; j++)
              diskVertex(gl, tex, outerRadius, deltaRadius, j, loops, sinCache[i], cosCache[i]);
            gl.glEnd();
          }
        }
        for (int j = 0; j <= loops; j += loops) {
          diskLoop(gl, tex, outerRadius, deltaRadius, j, loops, slices, sinCache, cosCache);
          if (innerRadius == outerRadius)
            break;
        }
      }
      default -> {
      }
    }
  }

  static void diskVertex(GL gl, boolean tex, double outerRadius, float deltaRadius, int j,
      int loops, float sin, float cos) {
    float radiusLow = (float) (outerRadius - deltaRadius * ((float) j / loops));
    if (tex) {
      float texLow = (float) (radiusLow / outerRadius / 2);
      gl.glTexCoord2f(texLow * sin + 0.5f, texLow * cos + 0.5f);
    }
    gl.glVertex3f(radiusLow * sin, radiusLow * cos, 0);
  }

  static void diskLoop(GL gl, boolean tex, double outerRadius, float deltaRadius, int j, int loops,
      int slices, float[] sinCache, float[] cosCache) {
    float radiusLow = (float) (outerRadius - deltaRadius * ((float) j / loops));
    float texLow = tex ? (float) (radiusLow / outerRadius / 2) : 0;
    gl.glBegin(GL.GL_LINE_STRIP);
    for (int i = 0; i <= slices; i++) {
      if (tex)
        gl.glTexCoord2f(texLow * sinCache[i] + 0.5f, texLow * cosCache[i] + 0.5f);
      gl.glVertex3f(radiusLow * sinCache[i], radiusLow * cosCache[i], 0);
    }
    gl.glEnd();
  }

  public static void gluSphere(GL gl, MemorySegment quadric, double radius, int slices,
      int stacks) {
    Quadric q = quadric(quadric);
    if (slices >= CACHE_SIZE)
      slices = CACHE_SIZE - 1;
    if (stacks >= CACHE_SIZE)
      stacks = CACHE_SIZE - 1;
    if (slices < 2 || stacks < 1 || radius < 0)
      return;

    float[] sinCache1a = new float[CACHE_SIZE], cosCache1a = new float[CACHE_SIZE];
    float[] sinCache2a = new float[CACHE_SIZE], cosCache2a = new float[CACHE_SIZE];
    float[] sinCache3a = new float[CACHE_SIZE], cosCache3a = new float[CACHE_SIZE];
    float[] sinCache1b = new float[CACHE_SIZE], cosCache1b = new float[CACHE_SIZE];
    float[] sinCache2b = new float[CACHE_SIZE], cosCache2b = new float[CACHE_SIZE];
    float[] sinCache3b = new float[CACHE_SIZE], cosCache3b = new float[CACHE_SIZE];

    // The GLU of SGI only computes the normals at the vertices (cache 2) for flat normals in LINE
    // style, but uses them in POINT and SILHOUETTE styles too, uninitialized : computed here
    boolean needCache2 = q.normals == GLU_SMOOTH || q.normals == GLU_FLAT;
    boolean needCache3 = q.normals == GLU_FLAT && q.drawStyle != GLU_POINT;
    float sign = q.orientation == GLU_OUTSIDE ? 1 : -1;

    for (int i = 0; i < slices; i++) {
      float angle = (float) (2 * PI * i / slices);
      sinCache1a[i] = sin(angle);
      cosCache1a[i] = cos(angle);
      if (needCache2) {
        sinCache2a[i] = sinCache1a[i];
        cosCache2a[i] = cosCache1a[i];
      }
    }
    for (int j = 0; j <= stacks; j++) {
      float angle = (float) (PI * j / stacks);
      if (needCache2) {
        sinCache2b[j] = sign * sin(angle);
        cosCache2b[j] = sign * cos(angle);
      }
      sinCache1b[j] = (float) (radius * sin(angle));
      cosCache1b[j] = (float) (radius * cos(angle));
    }
    // Make sure it comes to a point
    sinCache1b[0] = 0;
    sinCache1b[stacks] = 0;

    if (needCache3) {
      for (int i = 0; i < slices; i++) {
        float angle = (float) (2 * PI * (i - 0.5) / slices);
        sinCache3a[i] = sin(angle);
        cosCache3a[i] = cos(angle);
      }
      for (int j = 0; j <= stacks; j++) {
        float angle = (float) (PI * (j - 0.5) / stacks);
        sinCache3b[j] = sign * sin(angle);
        cosCache3b[j] = sign * cos(angle);
      }
    }
    sinCache1a[slices] = sinCache1a[0];
    cosCache1a[slices] = cosCache1a[0];
    sinCache2a[slices] = sinCache2a[0];
    cosCache2a[slices] = cosCache2a[0];
    sinCache3a[slices] = sinCache3a[0];
    cosCache3a[slices] = cosCache3a[0];

    boolean outside = q.orientation == GLU_OUTSIDE;
    boolean tex = q.textureCoords;
    float sintemp1, sintemp2, sintemp3 = 0, sintemp4 = 0, costemp1, costemp2 = 0, costemp3 = 0,
        costemp4 = 0, zLow, zHigh;

    switch (q.drawStyle) {
      case GLU_FILL -> {
        int start, finish;
        // The ends as triangle fans, if not texturing
        if (!tex) {
          start = 1;
          finish = stacks - 1;

          // Low end first (j == 0 iteration)
          sintemp2 = sinCache1b[1];
          zHigh = cosCache1b[1];
          if (q.normals == GLU_FLAT) {
            sintemp3 = sinCache3b[1];
            costemp3 = cosCache3b[1];
          } else if (q.normals == GLU_SMOOTH) {
            sintemp3 = sinCache2b[1];
            costemp3 = cosCache2b[1];
            gl.glNormal3f(sinCache2a[0] * sinCache2b[0], cosCache2a[0] * sinCache2b[0], cosCache2b[0]);
          }
          gl.glBegin(GL.GL_TRIANGLE_FAN);
          gl.glVertex3f(0, 0, (float) radius);
          fan(gl, q, outside, slices, sintemp2, zHigh, sintemp3, costemp3, sinCache1a, cosCache1a,
              sinCache2a, cosCache2a, sinCache3a, cosCache3a);
          gl.glEnd();

          // High end next (j == stacks-1 iteration)
          sintemp2 = sinCache1b[stacks - 1];
          zHigh = cosCache1b[stacks - 1];
          if (q.normals == GLU_FLAT) {
            sintemp3 = sinCache3b[stacks];
            costemp3 = cosCache3b[stacks];
          } else if (q.normals == GLU_SMOOTH) {
            sintemp3 = sinCache2b[stacks - 1];
            costemp3 = cosCache2b[stacks - 1];
            gl.glNormal3f(sinCache2a[stacks] * sinCache2b[stacks],
                cosCache2a[stacks] * sinCache2b[stacks], cosCache2b[stacks]);
          }
          gl.glBegin(GL.GL_TRIANGLE_FAN);
          gl.glVertex3f(0, 0, (float) -radius);
          fan(gl, q, !outside, slices, sintemp2, zHigh, sintemp3, costemp3, sinCache1a, cosCache1a,
              sinCache2a, cosCache2a, sinCache3a, cosCache3a);
          gl.glEnd();
        } else {
          start = 0;
          finish = stacks;
        }
        for (int j = start; j < finish; j++) {
          zLow = cosCache1b[j];
          zHigh = cosCache1b[j + 1];
          sintemp1 = sinCache1b[j];
          sintemp2 = sinCache1b[j + 1];
          if (q.normals == GLU_FLAT) {
            sintemp4 = sinCache3b[j + 1];
            costemp4 = cosCache3b[j + 1];
          } else if (q.normals == GLU_SMOOTH) {
            if (outside) {
              sintemp3 = sinCache2b[j + 1];
              costemp3 = cosCache2b[j + 1];
              sintemp4 = sinCache2b[j];
              costemp4 = cosCache2b[j];
            } else {
              sintemp3 = sinCache2b[j];
              costemp3 = cosCache2b[j];
              sintemp4 = sinCache2b[j + 1];
              costemp4 = cosCache2b[j + 1];
            }
          }

          gl.glBegin(GL.GL_QUAD_STRIP);
          for (int i = 0; i <= slices; i++) {
            if (q.normals == GLU_SMOOTH)
              gl.glNormal3f(sinCache2a[i] * sintemp3, cosCache2a[i] * sintemp3, costemp3);
            if (outside) {
              if (tex)
                gl.glTexCoord2f(1 - (float) i / slices, 1 - (float) (j + 1) / stacks);
              gl.glVertex3f(sintemp2 * sinCache1a[i], sintemp2 * cosCache1a[i], zHigh);
            } else {
              if (tex)
                gl.glTexCoord2f(1 - (float) i / slices, 1 - (float) j / stacks);
              gl.glVertex3f(sintemp1 * sinCache1a[i], sintemp1 * cosCache1a[i], zLow);
            }
            if (q.normals == GLU_SMOOTH)
              gl.glNormal3f(sinCache2a[i] * sintemp4, cosCache2a[i] * sintemp4, costemp4);
            else if (q.normals == GLU_FLAT)
              gl.glNormal3f(sinCache3a[i] * sintemp4, cosCache3a[i] * sintemp4, costemp4);
            if (outside) {
              if (tex)
                gl.glTexCoord2f(1 - (float) i / slices, 1 - (float) j / stacks);
              gl.glVertex3f(sintemp1 * sinCache1a[i], sintemp1 * cosCache1a[i], zLow);
            } else {
              if (tex)
                gl.glTexCoord2f(1 - (float) i / slices, 1 - (float) (j + 1) / stacks);
              gl.glVertex3f(sintemp2 * sinCache1a[i], sintemp2 * cosCache1a[i], zHigh);
            }
          }
          gl.glEnd();
        }
      }
      case GLU_POINT -> {
        gl.glBegin(GL.GL_POINTS);
        for (int j = 0; j <= stacks; j++) {
          sintemp1 = sinCache1b[j];
          costemp1 = cosCache1b[j];
          if (q.normals == GLU_FLAT || q.normals == GLU_SMOOTH) {
            sintemp2 = sinCache2b[j];
            costemp2 = cosCache2b[j];
          } else {
            sintemp2 = 0;
          }
          for (int i = 0; i < slices; i++) {
            if (q.normals == GLU_FLAT || q.normals == GLU_SMOOTH)
              gl.glNormal3f(sinCache2a[i] * sintemp2, cosCache2a[i] * sintemp2, costemp2);
            if (tex)
              gl.glTexCoord2f(1 - (float) i / slices, 1 - (float) j / stacks);
            gl.glVertex3f(sintemp1 * sinCache1a[i], sintemp1 * cosCache1a[i], costemp1);
          }
        }
        gl.glEnd();
      }
      case GLU_LINE, GLU_SILHOUETTE -> {
        for (int j = 1; j < stacks; j++) {
          sintemp1 = sinCache1b[j];
          costemp1 = cosCache1b[j];
          if (q.normals == GLU_FLAT || q.normals == GLU_SMOOTH) {
            sintemp2 = sinCache2b[j];
            costemp2 = cosCache2b[j];
          } else {
            sintemp2 = 0;
          }
          gl.glBegin(GL.GL_LINE_STRIP);
          for (int i = 0; i <= slices; i++) {
            if (q.normals == GLU_FLAT)
              gl.glNormal3f(sinCache3a[i] * sintemp2, cosCache3a[i] * sintemp2, costemp2);
            else if (q.normals == GLU_SMOOTH)
              gl.glNormal3f(sinCache2a[i] * sintemp2, cosCache2a[i] * sintemp2, costemp2);
            if (tex)
              gl.glTexCoord2f(1 - (float) i / slices, 1 - (float) j / stacks);
            gl.glVertex3f(sintemp1 * sinCache1a[i], sintemp1 * cosCache1a[i], costemp1);
          }
          gl.glEnd();
        }
        for (int i = 0; i < slices; i++) {
          sintemp1 = sinCache1a[i];
          costemp1 = cosCache1a[i];
          if (q.normals == GLU_FLAT || q.normals == GLU_SMOOTH) {
            sintemp2 = sinCache2a[i];
            costemp2 = cosCache2a[i];
          } else {
            sintemp2 = 0;
          }
          gl.glBegin(GL.GL_LINE_STRIP);
          for (int j = 0; j <= stacks; j++) {
            if (q.normals == GLU_FLAT)
              gl.glNormal3f(sintemp2 * sinCache3b[j], costemp2 * sinCache3b[j], cosCache3b[j]);
            else if (q.normals == GLU_SMOOTH)
              gl.glNormal3f(sintemp2 * sinCache2b[j], costemp2 * sinCache2b[j], cosCache2b[j]);
            if (tex)
              gl.glTexCoord2f(1 - (float) i / slices, 1 - (float) j / stacks);
            gl.glVertex3f(sintemp1 * sinCache1b[j], costemp1 * sinCache1b[j], cosCache1b[j]);
          }
          gl.glEnd();
        }
      }
      default -> {
      }
    }
  }

  /**
   * The vertices of a fan at an end of a sphere : decreasing slices if <code>reverse</code>, as the
   * low end seen from outside and the high end seen from inside.
   */
  static void fan(GL gl, Quadric q, boolean reverse, int slices, float sintemp2, float zHigh,
      float sintemp3, float costemp3, float[] sinCache1a, float[] cosCache1a, float[] sinCache2a,
      float[] cosCache2a, float[] sinCache3a, float[] cosCache3a) {
    for (int k = 0; k <= slices; k++) {
      int i = reverse ? slices - k : k;
      if (q.normals == GLU_SMOOTH)
        gl.glNormal3f(sinCache2a[i] * sintemp3, cosCache2a[i] * sintemp3, costemp3);
      else if (q.normals == GLU_FLAT) {
        if (!reverse)
          gl.glNormal3f(sinCache3a[i] * sintemp3, cosCache3a[i] * sintemp3, costemp3);
        else if (i != slices)
          gl.glNormal3f(sinCache3a[i + 1] * sintemp3, cosCache3a[i + 1] * sintemp3, costemp3);
      }
      gl.glVertex3f(sintemp2 * sinCache1a[i], sintemp2 * cosCache1a[i], zHigh);
    }
  }
}
