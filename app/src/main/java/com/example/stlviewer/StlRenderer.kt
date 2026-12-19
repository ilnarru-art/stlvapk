package com.example.stlviewer

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class StlRenderer : GLSurfaceView.Renderer {

    // Параметры, которые меняются из UI-потока
    @Volatile var yaw = 30f
    @Volatile var pitch = 20f
    @Volatile var distance = 4.5f
    @Volatile var wireframe = false
    @Volatile var color = floatArrayOf(0.35f, 0.62f, 0.95f)

    private var program = 0
    private var aPos = 0
    private var aNormal = 0
    private var uMvp = 0
    private var uRot = 0
    private var uColor = 0
    private var uLit = 0

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val mv = FloatArray(16)
    private val mvp = FloatArray(16)

    // Интерливедный буфер: позиция(3) + нормаль(3) на вершину
    private var triBuf: FloatBuffer? = null
    private var triVertexCount = 0
    private var lineBuf: FloatBuffer? = null
    private var lineVertexCount = 0

    /** Вызывать только из GL-потока (через GLSurfaceView.queueEvent). */
    fun setMesh(mesh: Mesh) {
        val cx = (mesh.min[0] + mesh.max[0]) / 2
        val cy = (mesh.min[1] + mesh.max[1]) / 2
        val cz = (mesh.min[2] + mesh.max[2]) / 2
        val maxDim = maxOf(mesh.max[0] - mesh.min[0], mesh.max[1] - mesh.min[1], mesh.max[2] - mesh.min[2])
        val scale = if (maxDim > 0f) 2f / maxDim else 1f

        val vertexCount = mesh.positions.size / 3
        val buf = ByteBuffer.allocateDirect(vertexCount * 6 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in 0 until vertexCount) {
            buf.put((mesh.positions[i * 3] - cx) * scale)
            buf.put((mesh.positions[i * 3 + 1] - cy) * scale)
            buf.put((mesh.positions[i * 3 + 2] - cz) * scale)
            buf.put(mesh.normals[i * 3])
            buf.put(mesh.normals[i * 3 + 1])
            buf.put(mesh.normals[i * 3 + 2])
        }
        buf.position(0)
        triBuf = buf
        triVertexCount = vertexCount
        lineBuf = null
        lineVertexCount = 0
        distance = 4.5f
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.086f, 0.11f, 0.18f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        val vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)

        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aNormal = GLES20.glGetAttribLocation(program, "aNormal")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uRot = GLES20.glGetUniformLocation(program, "uRot")
        uColor = GLES20.glGetUniformLocation(program, "uColor")
        uLit = GLES20.glGetUniformLocation(program, "uLit")
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val aspect = width.toFloat() / maxOf(height, 1)
        Matrix.perspectiveM(proj, 0, 45f, aspect, 0.1f, 100f)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val tri = triBuf ?: return

        Matrix.setLookAtM(view, 0, 0f, 0f, distance, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.setIdentityM(model, 0)
        Matrix.rotateM(model, 0, pitch, 1f, 0f, 0f)
        Matrix.rotateM(model, 0, yaw, 0f, 1f, 0f)
        Matrix.rotateM(model, 0, -90f, 1f, 0f, 0f) // большинство STL — Z вверх
        Matrix.multiplyMM(mv, 0, view, 0, model, 0)
        Matrix.multiplyMM(mvp, 0, proj, 0, mv, 0)

        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(uRot, 1, false, model, 0)

        if (wireframe) {
            val lines = lineBuf ?: buildLines(tri)
            if (lines != null) {
                GLES20.glUniform3f(uColor, 0.85f, 0.92f, 1f)
                GLES20.glUniform1f(uLit, 0f)
                bindAndDraw(lines, GLES20.GL_LINES, lineVertexCount)
                return
            }
        }
        GLES20.glUniform3fv(uColor, 1, color, 0)
        GLES20.glUniform1f(uLit, 1f)
        bindAndDraw(tri, GLES20.GL_TRIANGLES, triVertexCount)
    }

    private fun bindAndDraw(buf: FloatBuffer, mode: Int, count: Int) {
        buf.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 24, buf)
        buf.position(3)
        GLES20.glEnableVertexAttribArray(aNormal)
        GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, 24, buf)
        GLES20.glDrawArrays(mode, 0, count)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aNormal)
        buf.position(0)
    }

    /** Строит буфер рёбер (по 3 линии на треугольник) из буфера треугольников. */
    private fun buildLines(tri: FloatBuffer): FloatBuffer? {
        return try {
            val triangles = triVertexCount / 3
            val out = ByteBuffer.allocateDirect(triangles * 6 * 6 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            val v = FloatArray(6)
            fun put(index: Int) {
                for (k in 0 until 6) v[k] = tri.get(index * 6 + k)
                out.put(v)
            }
            for (t in 0 until triangles) {
                val a = t * 3
                put(a); put(a + 1)
                put(a + 1); put(a + 2)
                put(a + 2); put(a)
            }
            out.position(0)
            lineBuf = out
            lineVertexCount = triangles * 6
            out
        } catch (e: OutOfMemoryError) {
            Log.e("StlRenderer", "Недостаточно памяти для каркаса", e)
            null
        }
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e("StlRenderer", "Shader error: " + GLES20.glGetShaderInfoLog(shader))
        }
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 uMvp;
            uniform mat4 uRot;
            attribute vec3 aPos;
            attribute vec3 aNormal;
            varying vec3 vNormal;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
                vNormal = (uRot * vec4(aNormal, 0.0)).xyz;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec3 uColor;
            uniform float uLit;
            varying vec3 vNormal;
            void main() {
                vec3 n = normalize(vNormal);
                vec3 l1 = normalize(vec3(0.4, 0.7, 0.6));
                vec3 l2 = normalize(vec3(-0.6, -0.2, 0.5));
                float d = abs(dot(n, l1)) * 0.65 + abs(dot(n, l2)) * 0.25;
                float shade = mix(1.0, 0.25 + d, uLit);
                gl_FragColor = vec4(uColor * shade, 1.0);
            }
        """
    }
}
