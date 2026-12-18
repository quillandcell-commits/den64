/*
 * Den64 demo games: "Hollow Hop" and friends.
 * Copyright (c) 2026 Quill and Cell LLC. Original code; every model and colour is made here.
 *
 * Bare metal: no SDK, no RSP microcode. The CPU transforms, lights and clips the scene,
 * then sends shaded, z-buffered triangles straight to the RDP (DPC registers).
 * The triangle setup maths is adapted from libdragon's rdpq_tri.c (public domain, the
 * Unlicense: https://github.com/DragonMinded/libdragon).
 */
typedef unsigned int u32;
typedef int s32;
typedef unsigned short u16;
typedef unsigned char u8;
typedef signed char s8;
typedef unsigned long long u64;

#ifndef THEME
#define THEME 0   /* 0 Hollow Hop (day), 1 Night Hop, 2 Dune Dash, 3 Candy Isle (hack) */
#endif

#define REG(a) (*(volatile u32 *)(a))
#define VI 0xA4400000
#define DPC 0xA4100000
#define SI 0xA4800000

#define FB0_PHYS 0x00100000
#define FB1_PHYS 0x00140000
#define Z_PHYS   0x00180000
#define CMD_PHYS 0x00200000
#define CMD_WORDS (0x180000 / 4)
#define PIF_PHYS 0x003F0000

#define W 320
#define H 240
#define PI 3.14159265f

/* ------------------------------------------------------------------ small maths */
static inline s32 trunc_s(float f);
static float floorf_(float x) { s32 i = trunc_s(x); return (float)(i - (x < (float)i)); }
static float fabsf_(float x) { return x < 0 ? -x : x; }
static float sqrtf_(float x) { return __builtin_sqrtf(x); }
static float sinf_(float x)
{
    float k = floorf_(x / (2 * PI) + 0.5f);
    x -= k * 2 * PI;                       /* -pi..pi */
    float s = 1;
    if (x > PI / 2) x = PI - x;
    else if (x < -PI / 2) x = -PI - x;
    float x2 = x * x;
    return s * x * (1 - x2 / 6 * (1 - x2 / 20 * (1 - x2 / 42 * (1 - x2 / 72))));
}
static float cosf_(float x) { return sinf_(x + PI / 2); }
static float atan2f_(float y, float x)
{
    float ax = fabsf_(x), ay = fabsf_(y);
    if (ax < 1e-6f && ay < 1e-6f) return 0;
    float a = (ax > ay) ? ay / ax : ax / ay;
    float s = a * a;
    float r = ((-0.0464964749f * s + 0.15931422f) * s - 0.327622764f) * s * a + a;
    if (ay > ax) r = PI / 2 - r;
    if (x < 0) r = PI - r;
    if (y < 0) r = -r;
    return r;
}
static float clampf(float v, float lo, float hi) { return v < lo ? lo : v > hi ? hi : v; }

/* ------------------------------------------------------------------ RDP command list */
static volatile u32 *cmd = (volatile u32 *)(0xA0000000 | CMD_PHYS);
static u32 ncmd;
static void out2(u32 hi, u32 lo) { if (ncmd < CMD_WORDS - 2) { cmd[ncmd++] = hi; cmd[ncmd++] = lo; } }
static void out1(u32 w) { if (ncmd < CMD_WORDS) cmd[ncmd++] = w; }

#define SOM_FILL     0x0030000000000000ull
#define SOM_1CYC     0x0000000000000000ull
#define SOM_NODITHER 0x000000F000000000ull
#define SOM_ZCMP     0x10ull
#define SOM_ZWR      0x20ull
#define CC_SHADE     0x00887f1088fe793cull

static void set_mode(u64 som) { out2(0x27000000, 0); out2(0x2F000000 | (u32)(som >> 32), (u32)som); }
static void set_combine(u64 cc) { out2(0x3C000000 | (u32)(cc >> 32), (u32)cc); }
static void set_image(u32 phys) { out2(0x3F000000 | (0 << 21) | (2 << 19) | (W - 1), phys); }
static void set_fill(u32 c32) { out2(0x37000000, c32); }
static void fill_rect(int x0, int y0, int x1, int y1)   /* inclusive, fill mode */
{
    if (x0 < 0) x0 = 0; if (y0 < 0) y0 = 0;
    if (x1 > W - 1) x1 = W - 1; if (y1 > H - 1) y1 = H - 1;
    if (x1 < x0 || y1 < y0) return;
    out2(0x36000000 | ((x1 << 2) << 12) | (y1 << 2), ((x0 << 2) << 12) | (y0 << 2));
}
static u16 rgb16(float r, float g, float b)
{
    int R = (int)(clampf(r, 0, 1) * 31 + 0.5f), G = (int)(clampf(g, 0, 1) * 31 + 0.5f), B = (int)(clampf(b, 0, 1) * 31 + 0.5f);
    return (u16)((R << 11) | (G << 6) | (B << 1) | 1);
}

static inline s32 trunc_s(float f) { s32 r; float t; __asm__("trunc.w.s %1, %2\n\tmfc1 %0, %1" : "=r"(r), "=f"(t) : "f"(f)); return r; }
static inline s32 fx16(float f)
{
    if (f >= 32767.f) return 0x7FFFFFFF;
    if (f < -32768.f) return (s32)0x80000000;
    float g = f * 65536.f;
    s32 i = trunc_s(g);
    return i - (g < (float)i);
}

typedef struct { float x, y, z, r, g, b; } sv_t;   /* screen vertex: z 0..1, colour 0..1 */

/* Shaded + z-buffered triangle (RDP command 0x0D). Adapted from libdragon rdpq_tri.c. */
static void rdp_tri(const sv_t *v1, const sv_t *v2, const sv_t *v3, int zbuf)
{
    const sv_t *t;
    if (v1->y > v2->y) { t = v1; v1 = v2; v2 = t; }
    if (v2->y > v3->y) { t = v2; v2 = v3; v3 = t; }
    if (v1->y > v2->y) { t = v1; v1 = v2; v2 = t; }
    if (ncmd > CMD_WORDS - 40) return;

    const float x1 = v1->x, x2 = v2->x, x3 = v3->x;
    const float y1 = floorf_(v1->y * 4) / 4, y2 = floorf_(v2->y * 4) / 4, y3 = floorf_(v3->y * 4) / 4;
    s32 y1f = (s32)floorf_(v1->y * 4), y2f = (s32)floorf_(v2->y * 4), y3f = (s32)floorf_(v3->y * 4);
    float hx = x3 - x1, hy = y3 - y1, mx = x2 - x1, my = y2 - y1, lx = x3 - x2, ly = y3 - y2;
    float nz = hx * my - hy * mx;
    float attr = (fabsf_(nz) > 1e-9f) ? (-1.0f / nz) : 0;
    u32 lft = nz < 0;
    float ish = (fabsf_(hy) > 1e-9f) ? hx / hy : 0;
    float ism = (fabsf_(my) > 1e-9f) ? mx / my : 0;
    float isl = (fabsf_(ly) > 1e-9f) ? lx / ly : 0;
    float fy = floorf_(y1) - y1;
    float xh = x1 + fy * ish, xm = x1 + fy * ism, xl = x2;

    u32 id = zbuf ? 0x0D : 0x0C;
    out1((id << 24) | (lft << 23) | (y3f & 0x3FFF));
    out1(((y2f & 0x3FFF) << 16) | (y1f & 0x3FFF));
    out1(fx16(xl)); out1(fx16(isl)); out1(fx16(xh)); out1(fx16(ish)); out1(fx16(xm)); out1(fx16(ism));

    /* shade */
    float c1[4] = {v1->r, v1->g, v1->b, 1}, c2[4] = {v2->r, v2->g, v2->b, 1}, c3[4] = {v3->r, v3->g, v3->b, 1};
    s32 fin[4], dx[4], de[4], dy[4];
    for (int i = 0; i < 4; i++) {
        float m = (c2[i] - c1[i]) * 255.f, h = (c3[i] - c1[i]) * 255.f;
        float ddx = (hy * m - my * h) * attr, ddy = (mx * h - hx * m) * attr, dde = ddy + ddx * ish;
        fin[i] = fx16(c1[i] * 255.f + fy * dde); dx[i] = fx16(ddx); de[i] = fx16(dde); dy[i] = fx16(ddy);
    }
    out1((fin[0] & 0xffff0000) | (0xffff & (fin[1] >> 16)));
    out1((fin[2] & 0xffff0000) | (0xffff & (fin[3] >> 16)));
    out1((dx[0] & 0xffff0000) | (0xffff & (dx[1] >> 16)));
    out1((dx[2] & 0xffff0000) | (0xffff & (dx[3] >> 16)));
    out1((fin[0] << 16) | (fin[1] & 0xffff));
    out1((fin[2] << 16) | (fin[3] & 0xffff));
    out1((dx[0] << 16) | (dx[1] & 0xffff));
    out1((dx[2] << 16) | (dx[3] & 0xffff));
    out1((de[0] & 0xffff0000) | (0xffff & (de[1] >> 16)));
    out1((de[2] & 0xffff0000) | (0xffff & (de[3] >> 16)));
    out1((dy[0] & 0xffff0000) | (0xffff & (dy[1] >> 16)));
    out1((dy[2] & 0xffff0000) | (0xffff & (dy[3] >> 16)));
    out1((de[0] << 16) | (de[1] & 0xffff));
    out1((de[2] << 16) | (de[3] & 0xffff));
    out1((dy[0] << 16) | (dy[1] & 0xffff));
    out1((dy[2] << 16) | (dy[3] & 0xffff));

    if (zbuf) {
        float z1 = v1->z * 0x7FFF, z2 = v2->z * 0x7FFF, z3 = v3->z * 0x7FFF;
        float mz = z2 - z1, hz = z3 - z1;
        float dzdx = (hy * mz - my * hz) * attr, dzdy = (mx * hz - hx * mz) * attr, dzde = dzdy + dzdx * ish;
        out1(fx16(z1 + fy * dzde)); out1(fx16(dzdx)); out1(fx16(dzde)); out1(fx16(dzdy));
    }
}

static void rdp_submit_and_wait(void)
{
    out2(0x29000000, 0);   /* sync full */
    REG(DPC + 0x0C) = 0x15;   /* clear xbus, freeze, flush */
    REG(DPC + 0x00) = CMD_PHYS;
    REG(DPC + 0x04) = CMD_PHYS + ncmd * 4;
    for (int i = 0; i < 2000000; i++) {
        u32 st = REG(DPC + 0x0C);
        if (REG(DPC + 0x08) == REG(DPC + 0x04) && !(st & 0x60)) break;
    }
    ncmd = 0;
}

/* ------------------------------------------------------------------ matrices + scene state */
typedef struct { float m[16]; } mat4;     /* column-major like GL */
static mat4 stack[16];
static int sp;
#define M (stack[sp].m)
static float nrm[9];      /* normal matrix (cofactors of the 3x3), rebuilt on demand */
static int nrm_dirty = 1;
static mat4 view;
static float cur_r = 1, cur_g = 1, cur_b = 1;
static int lighting = 1, fogging = 1, culling = 1;
static float light[3], amb[3], dif[3], fogc[3], fog_start, fog_end, near_z = 0.5f, focal;

static void mul(float *r, const float *a, const float *b)
{
    float t[16];
    for (int c = 0; c < 4; c++) for (int rr = 0; rr < 4; rr++)
        t[c * 4 + rr] = a[rr] * b[c * 4] + a[4 + rr] * b[c * 4 + 1] + a[8 + rr] * b[c * 4 + 2] + a[12 + rr] * b[c * 4 + 3];
    for (int i = 0; i < 16; i++) r[i] = t[i];
}
static void identity(float *m) { for (int i = 0; i < 16; i++) m[i] = (i % 5) == 0; }
static void push(void) { stack[sp + 1] = stack[sp]; sp++; }
static void pop(void) { sp--; nrm_dirty = 1; }
static void translate(float x, float y, float z) { float t[16]; identity(t); t[12] = x; t[13] = y; t[14] = z; mul(M, M, t); }
static void scale(float x, float y, float z) { float t[16]; identity(t); t[0] = x; t[5] = y; t[10] = z; mul(M, M, t); nrm_dirty = 1; }
static void rotate(float deg, float x, float y, float z)
{
    float a = deg * PI / 180, c = cosf_(a), s = sinf_(a), t[16];
    identity(t);
    if (x) { t[5] = c; t[6] = s; t[9] = -s; t[10] = c; }
    else if (y) { t[0] = c; t[2] = -s; t[8] = s; t[10] = c; }
    else { t[0] = c; t[1] = s; t[4] = -s; t[5] = c; }
    mul(M, M, t);
    nrm_dirty = 1;
}
static void col(float r, float g, float b) { cur_r = r; cur_g = g; cur_b = b; }

static void build_nrm(void)
{
    const float *m = M;   /* cofactor matrix of the upper 3x3 = inverse-transpose * det */
    float a = m[0], b = m[4], c = m[8], d = m[1], e = m[5], f = m[9], g = m[2], h = m[6], i = m[10];
    nrm[0] = e * i - f * h; nrm[1] = -(d * i - f * g); nrm[2] = d * h - e * g;
    nrm[3] = -(b * i - c * h); nrm[4] = a * i - c * g; nrm[5] = -(a * h - b * g);
    nrm[6] = b * f - c * e; nrm[7] = -(a * f - c * d); nrm[8] = a * e - b * d;
    nrm_dirty = 0;
}

typedef struct { float x, y, z, r, g, b; } ev_t;   /* eye-space vertex, lit + fogged */

static void make_vertex(ev_t *o, float x, float y, float z, float nx, float ny, float nz)
{
    const float *m = M;
    float wx = m[0] * x + m[4] * y + m[8] * z + m[12];
    float wy = m[1] * x + m[5] * y + m[9] * z + m[13];
    float wz = m[2] * x + m[6] * y + m[10] * z + m[14];
    const float *v = view.m;
    o->x = v[0] * wx + v[4] * wy + v[8] * wz + v[12];
    o->y = v[1] * wx + v[5] * wy + v[9] * wz + v[13];
    o->z = v[2] * wx + v[6] * wy + v[10] * wz + v[14];
    float r = cur_r, g = cur_g, b = cur_b;
    if (lighting) {
        if (nrm_dirty) build_nrm();
        /* cofactor rows: n' = C * n (C as computed is the transpose-inverse up to scale) */
        float ox = nrm[0] * nx + nrm[3] * ny + nrm[6] * nz;
        float oy = nrm[1] * nx + nrm[4] * ny + nrm[7] * nz;
        float oz = nrm[2] * nx + nrm[5] * ny + nrm[8] * nz;
        float len = sqrtf_(ox * ox + oy * oy + oz * oz);
        float d = len > 1e-6f ? (ox * light[0] + oy * light[1] + oz * light[2]) / len : 0;
        if (d < 0) d = 0;
        r *= amb[0] + dif[0] * d; g *= amb[1] + dif[1] * d; b *= amb[2] + dif[2] * d;
    }
    if (fogging) {
        float dist = -o->z;
        float f = clampf((dist - fog_start) / (fog_end - fog_start), 0, 1);
        r += (fogc[0] - r) * f; g += (fogc[1] - g) * f; b += (fogc[2] - b) * f;
    }
    o->r = clampf(r, 0, 1); o->g = clampf(g, 0, 1); o->b = clampf(b, 0, 1);
}

static void project(sv_t *s, const ev_t *e)
{
    float iz = 1.0f / -e->z;
    s->x = W * 0.5f + e->x * focal * iz;
    s->y = H * 0.5f - e->y * focal * iz;
    /* hyperbolic depth: linear in screen space, so the RDP interpolates it correctly */
    float zf = (1.0f / near_z - iz) / (1.0f / near_z - 1.0f / 160.0f);
    s->z = clampf(zf, 0, 0.9999f);
    s->r = e->r; s->g = e->g; s->b = e->b;
}

static int tris_drawn;
/* is a world-space sphere (centre, radius) possibly on screen? */
static int visible(float wx, float wy, float wz, float r)
{
    const float *v = view.m;
    float ex = v[0] * wx + v[4] * wy + v[8] * wz + v[12];
    float ey = v[1] * wx + v[5] * wy + v[9] * wz + v[13];
    float ez = v[2] * wx + v[6] * wy + v[10] * wz + v[14];
    if (ez > -near_z + r) return 0;
    float d = -ez;
    float kx = (W * 0.5f) / focal, ky = (H * 0.5f) / focal;
    if (ex - r * 1.2f > d * kx || ex + r * 1.2f < -d * kx) return 0;
    if (ey - r * 1.2f > d * ky || ey + r * 1.2f < -d * ky) return 0;
    return 1;
}
static void emit_eye_tri(const ev_t *a, const ev_t *b, const ev_t *c)
{
    ev_t in[3] = {*a, *b, *c}, poly[4];
    int n = 0;
    float lim = -near_z;
    for (int i = 0; i < 3; i++) {   /* clip against the near plane */
        const ev_t *p = &in[i], *q = &in[(i + 1) % 3];
        int pin = p->z <= lim, qin = q->z <= lim;
        if (pin) poly[n++] = *p;
        if (pin != qin) {
            float t = (lim - p->z) / (q->z - p->z);
            ev_t *o = &poly[n++];
            o->x = p->x + (q->x - p->x) * t; o->y = p->y + (q->y - p->y) * t; o->z = lim;
            o->r = p->r + (q->r - p->r) * t; o->g = p->g + (q->g - p->g) * t; o->b = p->b + (q->b - p->b) * t;
        }
    }
    if (n < 3) return;
    sv_t s[4];
    for (int i = 0; i < n; i++) {
        project(&s[i], &poly[i]);
        if (s[i].x < -1500 || s[i].x > 1800 || s[i].y < -1500 || s[i].y > 1700) return;
    }
    float area = (s[1].x - s[0].x) * (s[2].y - s[0].y) - (s[2].x - s[0].x) * (s[1].y - s[0].y);
    if (fabsf_(area) < 0.05f) return;   /* degenerate: some RDP emulators draw garbage */
    if (culling && area >= 0) return;
    /* trivial off-screen reject */
    int allL = 1, allR = 1, allT = 1, allB = 1;
    for (int i = 0; i < n; i++) {
        allL &= s[i].x < 0; allR &= s[i].x > W; allT &= s[i].y < 0; allB &= s[i].y > H;
    }
    if (allL || allR || allT || allB) return;
    rdp_tri(&s[0], &s[1], &s[2], 1); tris_drawn++;
    if (n == 4) { rdp_tri(&s[0], &s[2], &s[3], 1); tris_drawn++; }
}

/* triangle in object space, per-vertex normals; CCW (seen from outside) is front */
static void tri(const float *p1, const float *p2, const float *p3, const float *n1, const float *n2, const float *n3)
{
    ev_t a, b, c;
    make_vertex(&a, p1[0], p1[1], p1[2], n1[0], n1[1], n1[2]);
    make_vertex(&b, p2[0], p2[1], p2[2], n2[0], n2[1], n2[2]);
    make_vertex(&c, p3[0], p3[1], p3[2], n3[0], n3[1], n3[2]);
    emit_eye_tri(&a, &b, &c);
}
static void tri_n(const float *p1, const float *p2, const float *p3, const float *n) { tri(p1, p2, p3, n, n, n); }

/* ------------------------------------------------------------------ primitive meshes */
#define SST 6
#define SSL 10
static float sph[SST + 1][SSL + 1][3];
static void init_sphere(void)
{
    for (int i = 0; i <= SST; i++) {
        float a = PI * ((float)i / SST - 0.5f);
        for (int j = 0; j <= SSL; j++) {
            float b = 2 * PI * j / SSL;
            sph[i][j][0] = cosf_(a) * cosf_(b); sph[i][j][1] = sinf_(a); sph[i][j][2] = cosf_(a) * sinf_(b);
        }
    }
}
static ev_t svc[SST + 1][SSL + 1];
static void sphere_lod(int step)   /* step 1 = full, 2 = half resolution */
{
    for (int i = 0; i <= SST; i += step) for (int j = 0; j <= SSL; j += step) {
        float *p = sph[i][j];
        make_vertex(&svc[i][j], p[0], p[1], p[2], p[0], p[1], p[2]);
    }
    for (int i = 0; i < SST; i += step) for (int j = 0; j < SSL; j += step) {
        ev_t *a = &svc[i][j], *b = &svc[i][j + step], *c = &svc[i + 1 * step][j + step], *d = &svc[i + step][j];
        emit_eye_tri(a, d, c);
        emit_eye_tri(a, c, b);
    }
}
static void sphere(void) { sphere_lod(1); }
static void sphere_lo(void) { sphere_lod(2); }
static ev_t cvb[17], cvt[17], ccb[17], cct[17];
static void cylinder(int sl, float r0, float r1)   /* y 0..1, cached ring vertices */
{
    int caps_top = r1 > 0;
    for (int j = 0; j <= sl; j++) {
        float b = 2 * PI * j / sl, c = cosf_(b), sn = sinf_(b);
        make_vertex(&cvb[j], c * r0, 0, sn * r0, c, r0 - r1, sn);
        make_vertex(&cvt[j], c * r1, 1, sn * r1, c, r0 - r1, sn);
        make_vertex(&ccb[j], c * r0, 0, sn * r0, 0, -1, 0);
        if (caps_top) make_vertex(&cct[j], c * r1, 1, sn * r1, 0, 1, 0);
    }
    ev_t cb, ct;
    make_vertex(&cb, 0, 0, 0, 0, -1, 0);
    if (caps_top) make_vertex(&ct, 0, 1, 0, 0, 1, 0);
    for (int j = 0; j < sl; j++) {
        if (caps_top) {
            emit_eye_tri(&cvb[j], &cvt[j], &cvt[j + 1]);
            emit_eye_tri(&cvb[j], &cvt[j + 1], &cvb[j + 1]);
        } else {
            emit_eye_tri(&cvb[j], &cvt[j], &cvb[j + 1]);   /* cone: one triangle up to the tip */
        }
        if (caps_top) emit_eye_tri(&ct, &cct[j + 1], &cct[j]);
        emit_eye_tri(&cb, &ccb[j], &ccb[j + 1]);
    }
}
static void cube(void)
{
    static const float n[6][3] = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
    for (int f = 0; f < 6; f++) {
        float nx = n[f][0], ny = n[f][1], nz = n[f][2];
        float ux = ny, uy = nz, uz = nx;
        float vx = ny * uz - nz * uy, vy = nz * ux - nx * uz, vz = nx * uy - ny * ux;
        float p[4][3];
        for (int k = 0; k < 4; k++) {
            float a = (k == 1 || k == 2) ? 1 : -1, b = (k >= 2) ? 1 : -1;
            p[k][0] = (nx + a * ux + b * vx) * 0.5f; p[k][1] = (ny + a * uy + b * vy) * 0.5f; p[k][2] = (nz + a * uz + b * vz) * 0.5f;
        }
        float e1[3] = {p[1][0]-p[0][0], p[1][1]-p[0][1], p[1][2]-p[0][2]};
        float e2[3] = {p[2][0]-p[0][0], p[2][1]-p[0][1], p[2][2]-p[0][2]};
        float cx = e1[1]*e2[2]-e1[2]*e2[1], cy = e1[2]*e2[0]-e1[0]*e2[2], cz = e1[0]*e2[1]-e1[1]*e2[0];
        if (cx*nx + cy*ny + cz*nz >= 0) { tri_n(p[0], p[1], p[2], n[f]); tri_n(p[0], p[2], p[3], n[f]); }
        else { tri_n(p[0], p[2], p[1], n[f]); tri_n(p[0], p[3], p[2], n[f]); }
    }
}

/* ------------------------------------------------------------------ themes */
#if THEME == 1
#define SKY_TOP 0.03f, 0.04f, 0.14f
#define SKY 0.10f, 0.13f, 0.32f
#define WATER 0.08f, 0.16f, 0.40f
#define GRASS_A 0.16f, 0.40f, 0.34f
#define GRASS_B 0.20f, 0.46f, 0.38f
#define SAND 0.55f, 0.52f, 0.45f
#define PATHC 0.45f, 0.38f, 0.42f
#define MOUNT 0.16f, 0.18f, 0.38f
#define AMB 0.30f, 0.32f, 0.52f
#define DIF 0.55f, 0.60f, 0.85f
#define FOG0 30.0f
#define FOG1 90.0f
#elif THEME == 2
#define SKY_TOP 0.55f, 0.55f, 0.92f
#define SKY 0.99f, 0.74f, 0.56f
#define WATER 0.20f, 0.62f, 0.70f
#define GRASS_A 0.93f, 0.68f, 0.38f
#define GRASS_B 0.97f, 0.75f, 0.45f
#define SAND 0.98f, 0.88f, 0.62f
#define PATHC 0.78f, 0.45f, 0.30f
#define MOUNT 0.85f, 0.50f, 0.45f
#define AMB 0.50f, 0.42f, 0.42f
#define DIF 0.70f, 0.60f, 0.48f
#define FOG0 22.0f
#define FOG1 70.0f
#elif THEME == 4
#define SKY_TOP 0.45f, 0.62f, 0.90f
#define SKY 0.86f, 0.92f, 0.98f
#define WATER 0.20f, 0.42f, 0.62f
#define GRASS_A 0.88f, 0.92f, 0.98f
#define GRASS_B 0.96f, 0.98f, 1.00f
#define SAND 0.70f, 0.80f, 0.90f
#define PATHC 0.55f, 0.75f, 0.95f
#define MOUNT 0.80f, 0.86f, 0.98f
#define AMB 0.55f, 0.58f, 0.66f
#define DIF 0.50f, 0.48f, 0.42f
#define FOG0 22.0f
#define FOG1 70.0f
#elif THEME == 3
#define SKY_TOP 0.62f, 0.50f, 0.95f
#define SKY 0.90f, 0.78f, 0.98f
#define WATER 0.30f, 0.78f, 0.80f
#define GRASS_A 0.97f, 0.62f, 0.78f
#define GRASS_B 0.62f, 0.90f, 0.78f
#define SAND 0.99f, 0.93f, 0.80f
#define PATHC 0.98f, 0.98f, 0.98f
#define MOUNT 0.70f, 0.55f, 0.90f
#define AMB 0.55f, 0.50f, 0.60f
#define DIF 0.55f, 0.50f, 0.50f
#define FOG0 22.0f
#define FOG1 70.0f
#else
#define SKY_TOP 0.25f, 0.50f, 0.92f
#define SKY 0.70f, 0.86f, 0.99f
#define WATER 0.18f, 0.55f, 0.85f
#define GRASS_A 0.36f, 0.74f, 0.30f
#define GRASS_B 0.44f, 0.82f, 0.34f
#define SAND 0.93f, 0.82f, 0.55f
#define PATHC 0.80f, 0.62f, 0.38f
#define MOUNT 0.47f, 0.50f, 0.72f
#define AMB 0.45f, 0.45f, 0.55f
#define DIF 0.60f, 0.56f, 0.48f
#define FOG0 22.0f
#define FOG1 70.0f
#endif

static const float C_SKY_TOP[3] = {SKY_TOP}, C_SKY[3] = {SKY}, C_WATER[3] = {WATER}, C_GA[3] = {GRASS_A},
    C_GB[3] = {GRASS_B}, C_SAND[3] = {SAND}, C_PATH[3] = {PATHC}, C_MOUNT[3] = {MOUNT};

/* ------------------------------------------------------------------ world */
#define NCOINS 10
#define NTREES 9
static float coin_x[NCOINS], coin_z[NCOINS], coin_y[NCOINS];
static int coin_taken[NCOINS], coins_got;
static const float tree_x[NTREES] = {-6.5f, 5.8f, -4.0f, 7.0f, -7.5f, 3.0f, -2.0f, 8.5f, -9.0f};
static const float tree_z[NTREES] = {-3.0f, -5.0f, -8.0f, 1.5f, 3.0f, -9.5f, 7.0f, -1.5f, -6.0f};
static const float tree_s[NTREES] = {1.2f, 1.0f, 1.4f, 0.9f, 1.1f, 1.3f, 0.8f, 1.0f, 1.2f};

static float hfield(float x, float z)
{
    float d = sqrtf_(x * x + z * z);
    float h = 0.35f * sinf_(x * 0.45f) * cosf_(z * 0.38f) + 0.2f * sinf_((x + z) * 0.7f);
    if (d > 11.0f) h -= (d - 11.0f) * 0.9f;
    return h;
}

#define GN 26
static float hgrid[GN + 1][GN + 1];
static void init_world(void)
{
    for (int i = 0; i <= GN; i++) for (int j = 0; j <= GN; j++) hgrid[i][j] = hfield(i - GN / 2, j - GN / 2);
}

static void draw_tree(void)
{
#if THEME == 2
    col(0.30f, 0.62f, 0.35f);
    push(); scale(0.25f, 1.9f, 0.25f); cylinder(8, 1, 1); pop();
    push(); translate(0, 1.9f, 0); scale(0.25f, 0.25f, 0.25f); sphere(); pop();
    for (int s = -1; s <= 1; s += 2) {
        push(); translate(0.42f * s, 0.8f + 0.2f * s, 0); scale(0.17f, 0.7f, 0.17f); cylinder(8, 1, 1); pop();
        push(); translate(0.21f * s, 0.85f + 0.2f * s, 0); rotate(90, 0, 0, 1); scale(0.15f, 0.25f, 0.15f); translate(0, -0.5f, 0); cylinder(8, 1, 1); pop();
        push(); translate(0.42f * s, 1.5f + 0.2f * s, 0); scale(0.17f, 0.17f, 0.17f); sphere(); pop();
    }
#else
    push(); scale(0.22f, 1.2f, 0.22f); col(0.50f, 0.32f, 0.18f); cylinder(6, 1, 1); pop();
    push(); translate(0, 0.9f, 0); scale(1.0f, 1.3f, 1.0f);
#if THEME == 3
    col(0.98f, 0.55f, 0.70f);
#elif THEME == 4
    col(0.12f, 0.42f, 0.34f);
#else
    col(0.16f, 0.55f, 0.32f);
#endif
    cylinder(7, 1, 0); pop();
    push(); translate(0, 1.7f, 0); scale(0.75f, 1.1f, 0.75f);
#if THEME == 3
    col(1.0f, 0.72f, 0.82f);
#elif THEME == 4
    col(0.95f, 0.97f, 1.0f);
#else
    col(0.20f, 0.64f, 0.36f);
#endif
    cylinder(7, 1, 0); pop();
#endif
}

static void draw_world(float camx, float camz)
{
    /* water: a grid of tiles so the near-plane clip stays small */
    culling = 0;
    col(C_WATER[0], C_WATER[1], C_WATER[2]);
    float up[3] = {0, 1, 0};
    for (int i = -5; i < 5; i++) for (int j = -5; j < 5; j++) {
        float x0 = i * 8.0f, z0 = j * 8.0f, x1 = x0 + 8, z1 = z0 + 8;
        if (x1 > -12 && x0 < 12 && z1 > -12 && z0 < 12 && !(x0 < -10 || x1 > 10 || z0 < -10 || z1 > 10)) continue;
        float a[3] = {x0, -0.6f, z0}, b[3] = {x0, -0.6f, z1}, c[3] = {x1, -0.6f, z1}, d[3] = {x1, -0.6f, z0};
        tri_n(a, b, c, up); tri_n(a, c, d, up);
    }
    /* ground: light + fog factors per grid vertex, computed once per frame */
    static ev_t gv[GN + 1][GN + 1];
    static float gfog[GN + 1][GN + 1];
    {
        int lf = fogging; fogging = 0;
        col(1, 1, 1);
        for (int i = 0; i <= GN; i++) for (int j = 0; j <= GN; j++) {
            float hx = (i > 0 && i < GN) ? hgrid[i + 1][j] - hgrid[i - 1][j] : 0;
            float hz = (j > 0 && j < GN) ? hgrid[i][j + 1] - hgrid[i][j - 1] : 0;
            make_vertex(&gv[i][j], i - GN / 2, hgrid[i][j], j - GN / 2, -hx * 0.5f, 1, -hz * 0.5f);
            gfog[i][j] = clampf((-gv[i][j].z - fog_start) / (fog_end - fog_start), 0, 1);
        }
        fogging = lf;
    }
    for (int i = 0; i < GN; i++) for (int j = 0; j < GN; j++) {
        float x0 = i - GN / 2, z0 = j - GN / 2, x1 = x0 + 1, z1 = z0 + 1;
        float h00 = hgrid[i][j], h10 = hgrid[i + 1][j], h01 = hgrid[i][j + 1], h11 = hgrid[i + 1][j + 1];
        (void)x1; (void)z1;
        float hm = (h00 + h10 + h01 + h11) * 0.25f;
        if (hm < -0.9f) continue;
        {
            ev_t *a = &gv[i][j], *b = &gv[i + 1][j + 1];
            float zc = (a->z + b->z) * 0.5f, xc = (a->x + b->x) * 0.5f;
            if (zc > 1.5f) continue;                                   /* behind the camera */
            if (zc < -1.5f && fabsf_(xc) > -zc * (W * 0.5f / focal) + 1.6f) continue;   /* off to the side */
        }
        (void)camx; (void)camz;
        const float *c;
        float d = sqrtf_((x0 + 0.5f) * (x0 + 0.5f) + (z0 + 0.5f) * (z0 + 0.5f));
        if (hm < -0.35f) c = C_SAND;
        else if (fabsf_(d - 5.0f) < 0.75f) c = C_PATH;
        else c = ((i + j) & 1) ? C_GA : C_GB;
        ev_t q[4];
        const int ii[4] = {i, i + 1, i, i + 1}, jj[4] = {j, j, j + 1, j + 1};
        for (int k = 0; k < 4; k++) {
            ev_t *g = &gv[ii[k]][jj[k]]; float f = gfog[ii[k]][jj[k]];
            q[k] = *g;
            q[k].r = c[0] * g->r; q[k].g = c[1] * g->g; q[k].b = c[2] * g->b;
            q[k].r += (fogc[0] - q[k].r) * f; q[k].g += (fogc[1] - q[k].g) * f; q[k].b += (fogc[2] - q[k].b) * f;
        }
        emit_eye_tri(&q[0], &q[2], &q[1]);
        emit_eye_tri(&q[1], &q[2], &q[3]);
    }
    culling = 1;

    /* distant hills */
    for (int k = 0; k < 14; k++) {
        float a = 2 * PI * k / 14 + 0.2f, r = 34 + 4 * sinf_(k * 1.7f);
        if (!visible(cosf_(a) * r, 5, sinf_(a) * r, 12)) continue;
        push();
        translate(cosf_(a) * r, -1.0f, sinf_(a) * r);
        float h = 9 + 5 * sinf_(k * 2.3f + 1), w = 7 + 2 * cosf_(k * 1.3f);
        scale(w, h, w);
        col(C_MOUNT[0] + 0.05f * (k % 3), C_MOUNT[1], C_MOUNT[2]);
        cylinder(8, 1, 0);
        pop();
    }

    /* the den */
    push();
    translate(-2.5f, hfield(-2.5f, -4.5f), -4.5f);
    rotate(20, 0, 1, 0);
    push(); translate(0, 0.9f, 0); scale(2.4f, 1.8f, 2.0f); col(0.85f, 0.55f, 0.32f); cube(); pop();
    push(); translate(0, 1.8f, 0); scale(1.9f, 1.3f, 1.9f); rotate(45, 0, 1, 0);
#if THEME == 3
    col(0.55f, 0.85f, 0.95f);
#else
    col(0.85f, 0.25f, 0.22f);
#endif
    cylinder(4, 1, 0); pop();
    push(); translate(0, 0.55f, 1.01f); scale(0.6f, 1.1f, 0.05f); col(0.35f, 0.2f, 0.12f); cube(); pop();
    int lit = lighting;
#if THEME == 1
    lighting = 0;
#endif
    push(); translate(0.75f, 1.2f, 1.01f); scale(0.45f, 0.45f, 0.05f); col(1.0f, 0.85f, 0.35f); cube(); pop();
    lighting = lit;
    pop();

    /* stepping blocks */
    for (int k = 0; k < 4; k++) {
        push();
        translate(4.5f + k * 1.1f, 0.3f + k * 0.45f + hfield(4.5f, 4), 4.0f - k * 0.8f);
        col(k & 1 ? 0.95f : 0.35f, k & 1 ? 0.72f : 0.70f, k & 1 ? 0.25f : 0.95f);
        scale(0.9f, 0.6f + k * 0.9f, 0.9f);
        translate(0, -0.5f, 0);
        cube();
        pop();
    }

    for (int t = 0; t < NTREES; t++) {
        if (!visible(tree_x[t], 1.3f, tree_z[t], 1.8f * tree_s[t])) continue;
        push();
        translate(tree_x[t], hfield(tree_x[t], tree_z[t]) - 0.05f, tree_z[t]);
        scale(tree_s[t], tree_s[t], tree_s[t]);
        draw_tree();
        pop();
    }
}

static void draw_hero(float t, int moving)
{
    /* Pip: a round little den critter */
    float bob = moving ? fabsf_(sinf_(t * 10)) * 0.12f : sinf_(t * 2) * 0.03f;
    float swing = moving ? sinf_(t * 10) * 35 : 0;
    push();
    translate(0, bob, 0);
    for (int s = -1; s <= 1; s += 2) {
        push(); translate(0.22f * s, 0.12f, 0); rotate(swing * s, 1, 0, 0); translate(0, 0, 0.08f);
        scale(0.16f, 0.12f, 0.24f); col(0.95f, 0.55f, 0.20f); sphere_lo(); pop();
    }
    push(); translate(0, 0.62f, 0); scale(0.48f, 0.5f, 0.44f); col(0.37f, 0.74f, 0.70f); sphere(); pop();
    push(); translate(0, 0.58f, 0.25f); scale(0.3f, 0.32f, 0.22f); col(0.98f, 0.92f, 0.78f); sphere(); pop();
    for (int s = -1; s <= 1; s += 2) {
        push(); translate(0.46f * s, 0.68f, 0); rotate(-swing * s, 1, 0, 0); rotate(20 * s, 0, 0, 1);
        translate(0, -0.15f, 0); scale(0.11f, 0.22f, 0.11f); col(0.37f, 0.74f, 0.70f); sphere_lo(); pop();
    }
    push(); translate(0, 1.32f, 0.02f);
    push(); scale(0.42f, 0.38f, 0.40f); col(0.40f, 0.78f, 0.74f); sphere(); pop();
    for (int s = -1; s <= 1; s += 2) {
        push(); translate(0.26f * s, 0.32f, -0.02f); rotate(-18 * s, 0, 0, 1);
        scale(0.16f, 0.24f, 0.10f); col(0.40f, 0.78f, 0.74f); sphere_lo(); pop();
        push(); translate(0.26f * s, 0.33f, 0.05f); rotate(-18 * s, 0, 0, 1);
        scale(0.09f, 0.15f, 0.05f); col(0.97f, 0.62f, 0.62f); sphere_lo(); pop();
    }
    for (int s = -1; s <= 1; s += 2) {
        push(); translate(0.15f * s, 0.05f, 0.34f); scale(0.08f, 0.11f, 0.05f); col(0.08f, 0.08f, 0.15f); sphere_lo(); pop();
        push(); translate(0.13f * s + 0.02f, 0.09f, 0.38f); scale(0.03f, 0.03f, 0.02f); col(1, 1, 1); sphere_lo(); pop();
    }
    push(); translate(0, -0.06f, 0.39f); scale(0.07f, 0.05f, 0.05f); col(0.25f, 0.15f, 0.20f); sphere_lo(); pop();
    pop();
    push(); translate(0, 0.96f, 0); scale(0.42f, 0.09f, 0.40f); col(0.91f, 0.70f, 0.29f); cylinder(10, 1, 1); pop();
    pop();
}

static void reset_coins(void)
{
    for (int i = 0; i < NCOINS; i++) {
        float a = 2 * PI * i / NCOINS;
        coin_x[i] = cosf_(a) * 5.0f; coin_z[i] = sinf_(a) * 5.0f;
        coin_y[i] = hfield(coin_x[i], coin_z[i]) + 0.8f;
        coin_taken[i] = 0;
    }
    coins_got = 0;
}

/* ------------------------------------------------------------------ HUD (3x5 pixel font) */
static const u16 glyph[13] = {
    0x7B6F, 0x2C97, 0x73E7, 0x72CF, 0x5BC9, 0x79CF, 0x79EF, 0x7249, 0x7BEF, 0x7BCF, /* 0-9 */
    0x0AA8 /* x */, 0x12A4 /* / */, 0x0000,
};
static void draw_glyph(int g, int x, int y, int px)
{
    for (int r = 0; r < 5; r++) for (int c = 0; c < 3; c++)
        if (glyph[g] & (1 << (14 - (r * 3 + c)))) fill_rect(x + c * px, y + r * px, x + c * px + px - 1, y + r * px + px - 1);
}

/* ------------------------------------------------------------------ hardware */
static void vi_init(u32 fb)
{
    REG(VI + 0x00) = 0x00003202;           /* 16bpp, resample-only AA, pixel advance 3 */
    REG(VI + 0x04) = fb;
    REG(VI + 0x08) = W;
    REG(VI + 0x0C) = 0x200;
    REG(VI + 0x10) = 0;
    REG(VI + 0x14) = 0x03E52239;
    REG(VI + 0x18) = 0x20D;
    REG(VI + 0x1C) = 0xC15;
    REG(VI + 0x20) = 0x0C150C15;
    REG(VI + 0x24) = 0x006C02EC;
    REG(VI + 0x28) = 0x002501FF;
    REG(VI + 0x2C) = 0x000E0204;
    REG(VI + 0x30) = (0x100 * W) / 160;
    REG(VI + 0x34) = (0x100 * H) / 60;
}
static void vi_wait_vblank(void)
{
    for (int i = 0; i < 3000000 && REG(VI + 0x10) >= 0x10; i++) ;
    for (int i = 0; i < 3000000 && REG(VI + 0x10) < 0x10; i++) ;
}

static volatile u32 *pif_block = (volatile u32 *)(0xA0000000 | PIF_PHYS);
static volatile u32 *pif_out = (volatile u32 *)(0xA0000000 | (PIF_PHYS + 0x40));
static u16 pad_buttons;
static s8 pad_x, pad_y;
static void si_wait(void) { for (int i = 0; i < 1000000 && (REG(SI + 0x18) & 3); i++) ; }
static void read_pad(void)
{
    static const u32 blk[16] = {0xFF010401, 0xFFFFFFFF, 0xFE000000, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};
    for (int i = 0; i < 16; i++) pif_block[i] = blk[i];
    si_wait();
    REG(SI + 0x00) = PIF_PHYS;
    REG(SI + 0x10) = 0x1FC007C0;     /* DRAM -> PIF */
    si_wait();
    REG(SI + 0x00) = PIF_PHYS + 0x40;
    REG(SI + 0x04) = 0x1FC007C0;     /* PIF -> DRAM */
    si_wait();
    REG(SI + 0x18) = 0;              /* ack SI interrupt */
    u32 st = pif_out[0], d = pif_out[1];
    pad_buttons = d >> 16; pad_x = (s8)(d >> 8); pad_y = (s8)d;
    if (((st >> 16) & 0xC0) != 0) { pad_buttons = 0; pad_x = pad_y = 0; }   /* no controller */
}

/* player state lives at fixed addresses (handy for cheat codes, see README) */
static float px = 0, pz = 2.0f, pyaw = 0, t = 0, hop = 0, hopv = 0, camyaw = 0;
static inline u32 count_reg(void) { u32 c; __asm__ volatile("mfc0 %0, $9" : "=r"(c)); return c; }
/* ------------------------------------------------------------------ main */
static void look_at(float ex, float ey, float ez, float cx, float cy, float cz)
{
    float fx = cx - ex, fy = cy - ey, fz = cz - ez;
    float l = sqrtf_(fx * fx + fy * fy + fz * fz); fx /= l; fy /= l; fz /= l;
    float sx = fy * 0 - fz * 1, sy = fz * 0 - fx * 0, sz = fx * 1 - fy * 0;   /* f x up(0,1,0) */
    l = sqrtf_(sx * sx + sy * sy + sz * sz); sx /= l; sy /= l; sz /= l;
    float ux = sy * fz - sz * fy, uy = sz * fx - sx * fz, uz = sx * fy - sy * fx;
    float *m = view.m;
    m[0] = sx; m[4] = sy; m[8] = sz;
    m[1] = ux; m[5] = uy; m[9] = uz;
    m[2] = -fx; m[6] = -fy; m[10] = -fz;
    m[3] = m[7] = m[11] = 0;
    m[12] = -(sx * ex + sy * ey + sz * ez);
    m[13] = -(ux * ex + uy * ey + uz * ez);
    m[14] = (fx * ex + fy * ey + fz * ez);
    m[15] = 1;
}

int main(void)
{
    vi_init(FB0_PHYS);
    init_sphere();
    init_world();
    reset_coins();
    {
        const float a[3] = {AMB}, d[3] = {DIF};
        for (int i = 0; i < 3; i++) { amb[i] = a[i]; dif[i] = d[i]; fogc[i] = C_SKY[i]; }
        float l = sqrtf_(0.4f * 0.4f + 1 + 0.6f * 0.6f);
        light[0] = 0.4f / l; light[1] = 1 / l; light[2] = 0.6f / l;
        fog_start = FOG0; fog_end = FOG1;
        focal = 0.5f * H / 0.62f;   /* ~64 degree vertical field of view */
    }

    float idle = 0;
    int frame = 0;
    /* calibrate: COUNT ticks per video frame, so movement runs at real-time speed whatever the fps */
    vi_wait_vblank();
    u32 c0 = count_reg();
    vi_wait_vblank();
    float tpf = (float)(count_reg() - c0);
    if (tpf < 1000) tpf = 781250;
    u32 last = count_reg();
    u16 prev = 0;
    u32 fbs[2] = {FB0_PHYS, FB1_PHYS};

    while (1) {
        read_pad();
        u16 pressed = pad_buttons & ~prev; prev = pad_buttons;
        float sx = pad_x / 70.0f, sy = pad_y / 70.0f;
        if (pad_buttons & 0x0200) sx = -1;
        if (pad_buttons & 0x0100) sx = 1;
        if (pad_buttons & 0x0800) sy = 1;
        if (pad_buttons & 0x0400) sy = -1;
        if (fabsf_(sx) < 0.12f) sx = 0;
        if (fabsf_(sy) < 0.12f) sy = 0;
        sx = clampf(sx, -1, 1); sy = clampf(sy, -1, 1);
        if (pressed & 0x0002) camyaw += 0.5f;
        if (pressed & 0x0001) camyaw -= 0.5f;
        int moving = 0;
        u32 now = count_reg();
        float dt = clampf((float)(now - last) / tpf / 60.0f, 0.001f, 0.25f);
        last = now;
        float k = dt * 30.0f;   /* the tuning below was done for 30 fps */
        t += dt;
        if (sx != 0 || sy != 0) {
            idle = 0;
            float mx = sx * cosf_(camyaw) - sy * sinf_(camyaw);
            float mz = -sy * cosf_(camyaw) - sx * sinf_(camyaw);
            px += mx * 0.14f * k; pz += mz * 0.14f * k;
            pyaw = atan2f_(mx, mz);
            moving = 1;
        } else if ((idle += dt) > 3.0f) {
            /* attract mode: Pip strolls the coin path */
            float a = t * 0.35f;
            float nx = cosf_(a) * 5.0f, nz = sinf_(a) * 5.0f;
            pyaw = atan2f_(nx - px, nz - pz);
            px = nx; pz = nz; moving = 1;
            /* demo camera: swing round to a front three-quarter view of Pip */
            float want = -pyaw + 0.75f, dlt = want - camyaw;
            while (dlt > PI) dlt -= 2 * PI;
            while (dlt < -PI) dlt += 2 * PI;
            camyaw += dlt * clampf(dt * 1.5f, 0, 1);
        }
        float dd = sqrtf_(px * px + pz * pz);
        if (dd > 10) { px *= 10 / dd; pz *= 10 / dd; }
        if ((pressed & 0x8000) && hop <= 0) hopv = 0.22f;
        hop += hopv * k; hopv -= 0.02f * k;
        if (hop < 0) { hop = 0; hopv = 0; }
        if (pressed & 0x1000) reset_coins();
        float py = hfield(px, pz) + hop;
        for (int i = 0; i < NCOINS; i++) {
            if (coin_taken[i]) continue;
            float dx = coin_x[i] - px, dz = coin_z[i] - pz;
            if (dx * dx + dz * dz < 0.5f) { coin_taken[i] = 1; coins_got++; }
        }
        if (coins_got == NCOINS) reset_coins();

        /* ---- render */
        u32 fb = fbs[frame & 1];
        ncmd = 0;
        out2(0x2D000000, ((W << 2) << 12) | (H << 2));        /* scissor 0,0 - W,H */
        set_mode(SOM_FILL);
        out2(0x3F000000 | (2 << 19) | (W - 1), Z_PHYS);        /* clear Z */
        set_fill(0xFFFCFFFC);
        fill_rect(0, 0, W - 1, H - 1);
        out2(0x27000000, 0);
        set_image(fb);
        out2(0x3E000000, Z_PHYS);

        /* sky gradient */
        set_mode(SOM_1CYC | SOM_NODITHER);
        set_combine(CC_SHADE);
        {
            sv_t a = {0, 0, 0, C_SKY_TOP[0], C_SKY_TOP[1], C_SKY_TOP[2]}, b = {W, 0, 0, C_SKY_TOP[0], C_SKY_TOP[1], C_SKY_TOP[2]};
            sv_t c = {W, H * 0.62f, 0, C_SKY[0], C_SKY[1], C_SKY[2]}, d = {0, H * 0.62f, 0, C_SKY[0], C_SKY[1], C_SKY[2]};
            sv_t e = {W, H, 0, C_SKY[0], C_SKY[1], C_SKY[2]}, f = {0, H, 0, C_SKY[0], C_SKY[1], C_SKY[2]};
            rdp_tri(&a, &b, &c, 0); rdp_tri(&a, &c, &d, 0);
            rdp_tri(&d, &c, &e, 0); rdp_tri(&d, &e, &f, 0);
        }

        float camx = px - sinf_(camyaw) * 6.6f, camz = pz + cosf_(camyaw) * 6.6f;
        look_at(camx, py + 3.5f, camz, px, py + 1.1f, pz);
        sp = 0; identity(M); nrm_dirty = 1;

#if THEME == 1
        /* moon and stars (no fog, no light) */
        set_mode(SOM_1CYC | SOM_NODITHER);
        lighting = 0; fogging = 0;
        push(); translate(camx - 26, 13, camz - 50); scale(3.5f, 3.5f, 3.5f); col(1.0f, 0.95f, 0.75f); sphere(); pop();
        for (int k = 0; k < 60; k++) {
            float a = k * 2.399f, e = 0.12f + 0.30f * ((k * 37) % 100) / 100.0f;
            push(); translate(camx + cosf_(a) * 70 * cosf_(e), 70 * sinf_(e), camz + sinf_(a) * 70 * cosf_(e));
            scale(0.35f, 0.35f, 0.35f); col(1, 1, 0.9f); cube(); pop();
        }
        lighting = 1; fogging = 1;
#endif

        set_mode(SOM_1CYC | SOM_NODITHER | SOM_ZCMP | SOM_ZWR);
        tris_drawn = 0;
        draw_world(camx, camz);

        for (int i = 0; i < NCOINS; i++) {
            if (coin_taken[i]) continue;
            if (!visible(coin_x[i], coin_y[i], coin_z[i], 0.5f)) continue;
            push();
            translate(coin_x[i], coin_y[i] + 0.12f * sinf_(t * 3 + i), coin_z[i]);
            rotate(t * 120 + i * 30, 0, 1, 0);
            rotate(90, 1, 0, 0); translate(0, -0.06f, 0); scale(0.35f, 0.12f, 0.35f);
            float sa0 = amb[0], sa1 = amb[1], sa2 = amb[2];
            amb[0] = amb[1] = amb[2] = 0.85f;
            col(1.0f, 0.80f, 0.20f); cylinder(8, 1, 1);
            amb[0] = sa0; amb[1] = sa1; amb[2] = sa2;
            pop();
        }
        /* blob shadow */
        lighting = 0;
        push(); translate(px, hfield(px, pz) + 0.04f, pz); scale(0.55f, 0.01f, 0.5f);
        col(C_GA[0] * 0.55f, C_GA[1] * 0.55f, C_GA[2] * 0.55f); sphere_lo(); pop();
        lighting = 1;
        push();
        translate(px, py, pz);
        rotate(pyaw * 180 / PI, 0, 1, 0);
        draw_hero(t, moving);
        pop();

        /* HUD */
        set_mode(SOM_FILL);
        set_fill(((u32)rgb16(0.067f, 0.082f, 0.18f) << 16) | rgb16(0.067f, 0.082f, 0.18f));
        fill_rect(10, 10, 96, 30);
        u32 gold = rgb16(0.91f, 0.70f, 0.29f);
        set_fill((gold << 16) | gold);
        fill_rect(15, 14, 27, 26);
        u32 white = rgb16(0.96f, 0.96f, 0.97f);
        set_fill((white << 16) | white);
        draw_glyph(10, 33, 15, 2);
        if (coins_got >= 10) { draw_glyph(1, 43, 15, 2); draw_glyph(0, 51, 15, 2); }
        else draw_glyph(coins_got, 43, 15, 2);
        draw_glyph(11, 59, 15, 2);
        draw_glyph(1, 67, 15, 2); draw_glyph(0, 75, 15, 2);

        rdp_submit_and_wait();
        vi_wait_vblank();
        REG(VI + 0x04) = fb;
        frame++;
    }
}
