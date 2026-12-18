/*
 * Den64 Demo: "Hollow Hop". An original little 3D scene for Den64.
 * Copyright (c) 2026 Quill and Cell LLC. Built with libdragon (public domain, the Unlicense).
 * Every model and colour here is made in code; no outside art is used.
 */
#include <libdragon.h>
#include <GL/gl.h>
#include <GL/glu.h>
#include <GL/gl_integration.h>
#include <math.h>
#include <stdlib.h>

#define PI 3.14159265f
/* THEME 0 = Hollow Hop (day), 1 = Pip's Night Hop, 2 = Dune Dash (desert) */
#ifndef THEME
#define THEME 0
#endif
#if THEME == 1
#define SKY 0.07f, 0.09f, 0.24f
#define WATER 0.08f, 0.16f, 0.40f
#define GRASS_A 0.16f, 0.40f, 0.34f
#define GRASS_B 0.20f, 0.46f, 0.38f
#define SAND 0.55f, 0.52f, 0.45f
#define PATHC 0.45f, 0.38f, 0.42f
#define MOUNT 0.16f, 0.18f, 0.38f
#define AMB 0.30f, 0.30f, 0.50f
#define DIF 0.55f, 0.60f, 0.85f
#elif THEME == 3
#define SKY 0.80f, 0.72f, 0.98f
#define WATER 0.30f, 0.78f, 0.80f
#define GRASS_A 0.97f, 0.62f, 0.78f
#define GRASS_B 0.62f, 0.90f, 0.78f
#define SAND 0.99f, 0.93f, 0.80f
#define PATHC 0.98f, 0.98f, 0.98f
#define MOUNT 0.70f, 0.55f, 0.90f
#define AMB 0.55f, 0.50f, 0.60f
#define DIF 0.80f, 0.75f, 0.80f
#elif THEME == 2
#define SKY 0.98f, 0.72f, 0.55f
#define WATER 0.20f, 0.62f, 0.70f
#define GRASS_A 0.93f, 0.68f, 0.38f
#define GRASS_B 0.97f, 0.75f, 0.45f
#define SAND 0.98f, 0.88f, 0.62f
#define PATHC 0.78f, 0.45f, 0.30f
#define MOUNT 0.85f, 0.50f, 0.45f
#define AMB 0.50f, 0.42f, 0.42f
#define DIF 0.95f, 0.78f, 0.62f
#else
#define SKY 0.55f, 0.78f, 0.98f
#define WATER 0.18f, 0.55f, 0.85f
#define GRASS_A 0.36f, 0.74f, 0.30f
#define GRASS_B 0.44f, 0.82f, 0.34f
#define SAND 0.93f, 0.82f, 0.55f
#define PATHC 0.80f, 0.62f, 0.38f
#define MOUNT 0.47f, 0.50f, 0.72f
#define AMB 0.45f, 0.45f, 0.55f
#define DIF 0.85f, 0.80f, 0.70f
#endif
#define NCOINS 10
#define NTREES 9

static GLuint L_WORLD, L_TREE, L_COIN, L_SPHERE, L_CUBE, L_CONE, L_CYL;
static float px = 0, pz = 2.0f, pyaw = 0, ptime = 0, hop = 0, hopv = 0;
static float camyaw = 0;
static int coins_got = 0;
static bool coin_taken[NCOINS];
static float coin_x[NCOINS], coin_z[NCOINS], coin_y[NCOINS];
static float tree_x[NTREES] = {-6.5f, 5.8f, -4.0f, 7.0f, -7.5f, 3.0f, -2.0f, 8.5f, -9.0f};
static float tree_z[NTREES] = {-3.0f, -5.0f, -8.0f, 1.5f, 3.0f, -9.5f, 7.0f, -1.5f, -6.0f};
static float tree_s[NTREES] = {1.2f, 1.0f, 1.4f, 0.9f, 1.1f, 1.3f, 0.8f, 1.0f, 1.2f};
static rdpq_font_t *font;

static void col(float r, float g, float b) { glColor3f(r, g, b); }

/* ---- primitive meshes (unit sized) ---- */
static void build_sphere(int st, int sl)
{
    for (int i = 0; i < st; i++) {
        float a0 = PI * ((float)i / st - 0.5f), a1 = PI * ((float)(i + 1) / st - 0.5f);
        glBegin(GL_TRIANGLE_STRIP);
        for (int j = 0; j <= sl; j++) {
            float b = 2 * PI * j / sl;
            float x1 = cosf(a1) * cosf(b), y1 = sinf(a1), z1 = cosf(a1) * sinf(b);
            float x0 = cosf(a0) * cosf(b), y0 = sinf(a0), z0 = cosf(a0) * sinf(b);
            glNormal3f(x1, y1, z1); glVertex3f(x1, y1, z1);
            glNormal3f(x0, y0, z0); glVertex3f(x0, y0, z0);
        }
        glEnd();
    }
}

static void build_cyl(int sl, float r0, float r1)
{   /* from y=0 to y=1, radius r0 at bottom, r1 at top, with caps */
    glBegin(GL_TRIANGLE_STRIP);
    for (int j = 0; j <= sl; j++) {
        float b = 2 * PI * j / sl, c = cosf(b), s = sinf(b);
        glNormal3f(c, (r0 - r1), s);
        glVertex3f(c * r1, 1, s * r1);
        glVertex3f(c * r0, 0, s * r0);
    }
    glEnd();
    if (r1 > 0) {
        glBegin(GL_TRIANGLE_FAN); glNormal3f(0, 1, 0); glVertex3f(0, 1, 0);
        for (int j = sl; j >= 0; j--) { float b = 2 * PI * j / sl; glVertex3f(cosf(b) * r1, 1, sinf(b) * r1); }
        glEnd();
    }
    glBegin(GL_TRIANGLE_FAN); glNormal3f(0, -1, 0); glVertex3f(0, 0, 0);
    for (int j = 0; j <= sl; j++) { float b = 2 * PI * j / sl; glVertex3f(cosf(b) * r0, 0, sinf(b) * r0); }
    glEnd();
}

static void build_cube(void)
{
    static const float n[6][3] = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
    glBegin(GL_TRIANGLES);
    for (int f = 0; f < 6; f++) {
        float nx = n[f][0], ny = n[f][1], nz = n[f][2];
        float ux = ny, uy = nz, uz = nx;           /* tangent */
        float vx = ny*uz - nz*uy, vy = nz*ux - nx*uz, vz = nx*uy - ny*ux;
        float p[4][3];
        for (int k = 0; k < 4; k++) {
            float a = (k == 1 || k == 2) ? 1 : -1, b = (k >= 2) ? 1 : -1;
            p[k][0] = nx + a*ux + b*vx; p[k][1] = ny + a*uy + b*vy; p[k][2] = nz + a*uz + b*vz;
        }
        glNormal3f(nx, ny, nz);
        int idx[6] = {0,1,2, 0,2,3};
        /* pick winding so the face points outward (CCW from outside) */
        float e1[3] = {p[1][0]-p[0][0], p[1][1]-p[0][1], p[1][2]-p[0][2]};
        float e2[3] = {p[2][0]-p[0][0], p[2][1]-p[0][1], p[2][2]-p[0][2]};
        float cx = e1[1]*e2[2]-e1[2]*e2[1], cy = e1[2]*e2[0]-e1[0]*e2[2], cz = e1[0]*e2[1]-e1[1]*e2[0];
        bool flip = (cx*nx + cy*ny + cz*nz) < 0;
        for (int k = 0; k < 6; k++) { int q = idx[flip ? 5 - k : k]; glVertex3f(p[q][0]*0.5f, p[q][1]*0.5f, p[q][2]*0.5f); }
    }
    glEnd();
}

static float hfield(float x, float z)
{   /* gentle rolling ground, island shaped */
    float d = sqrtf(x*x + z*z);
    float h = 0.35f * sinf(x * 0.45f) * cosf(z * 0.38f) + 0.2f * sinf((x + z) * 0.7f);
    if (d > 11.0f) h -= (d - 11.0f) * 0.9f;
    return h;
}

static void build_world(void)
{
    /* water */
    glBegin(GL_TRIANGLES);
    glNormal3f(0, 1, 0);
    float W = 60;
    col(WATER);
    glVertex3f(-W, -0.6f, -W); glVertex3f(-W, -0.6f, W); glVertex3f(W, -0.6f, W);
    glVertex3f(-W, -0.6f, -W); glVertex3f(W, -0.6f, W); glVertex3f(W, -0.6f, -W);
    glEnd();

    /* grass island: flat shaded checker of two greens, sand at the shore */
    const int N = 26; const float S = 1.0f;
    glBegin(GL_TRIANGLES);
    for (int i = -N/2; i < N/2; i++) for (int j = -N/2; j < N/2; j++) {
        float x0 = i*S, z0 = j*S, x1 = x0+S, z1 = z0+S;
        float h00 = hfield(x0,z0), h10 = hfield(x1,z0), h01 = hfield(x0,z1), h11 = hfield(x1,z1);
        float hm = (h00+h10+h01+h11)*0.25f;
        if (hm < -0.9f) continue;
        bool chk = ((i + j) & 1);
        float r, g, b;
        if (hm < -0.35f)      { float c[3] = {SAND}; r = c[0]; g = c[1]; b = c[2]; }
        else if (chk)         { float c[3] = {GRASS_A}; r = c[0]; g = c[1]; b = c[2]; }
        else                  { float c[3] = {GRASS_B}; r = c[0]; g = c[1]; b = c[2]; }
        /* path: a warm dirt ring */
        float d = sqrtf((x0+0.5f)*(x0+0.5f) + (z0+0.5f)*(z0+0.5f));
        if (hm >= -0.35f && fabsf(d - 5.0f) < 0.75f) { float c[3] = {PATHC}; r = c[0]; g = c[1]; b = c[2]; }
        col(r, g, b);
        /* tri 1 */
        float ax = S, ay = h10-h00, az = 0, bx = 0, by = h01-h00, bz = S;
        float nx = ay*bz - az*by, ny = az*bx - ax*bz, nz = ax*by - ay*bx;
        if (ny < 0) { nx=-nx; ny=-ny; nz=-nz; }
        glNormal3f(nx, ny, nz);
        glVertex3f(x0,h00,z0); glVertex3f(x0,h01,z1); glVertex3f(x1,h10,z0);
        ax = 0; ay = h11-h10; az = S; bx = -S; by = h01-h10; bz = S;
        nx = ay*bz - az*by; ny = az*bx - ax*bz; nz = ax*by - ay*bx;
        if (ny < 0) { nx=-nx; ny=-ny; nz=-nz; }
        glNormal3f(nx, ny, nz);
        glVertex3f(x1,h10,z0); glVertex3f(x0,h01,z1); glVertex3f(x1,h11,z1);
    }
    glEnd();

    /* distant mountains ring */
    for (int k = 0; k < 14; k++) {
        float a = 2*PI*k/14 + 0.2f, r = 34 + 4*sinf(k*1.7f);
        glPushMatrix();
        glTranslatef(cosf(a)*r, -1.0f, sinf(a)*r);
        float h = 9 + 5*sinf(k*2.3f + 1), w = 7 + 2*cosf(k*1.3f);
        glScalef(w, h, w);
        { float c[3] = {MOUNT}; col(c[0] + 0.05f*(k%3), c[1], c[2]); }
        glCallList(L_CONE);
        glPopMatrix();
    }

    /* a little wooden den (house) */
    glPushMatrix();
    glTranslatef(-2.5f, hfield(-2.5f,-4.5f), -4.5f);
    glRotatef(20, 0, 1, 0);
    glPushMatrix(); glTranslatef(0, 0.9f, 0); glScalef(2.4f, 1.8f, 2.0f); col(0.85f, 0.55f, 0.32f); glCallList(L_CUBE); glPopMatrix();
    glPushMatrix(); glTranslatef(0, 1.8f, 0); glScalef(1.9f, 1.3f, 1.9f); glRotatef(45,0,1,0); col(0.85f, 0.25f, 0.22f);
    /* 4-sided cone roof */
    glBegin(GL_TRIANGLES);
    for (int s = 0; s < 4; s++) {
        float a0 = PI/2*s, a1 = PI/2*(s+1);
        float mx = cosf((a0+a1)/2), mz = sinf((a0+a1)/2);
        glNormal3f(mx, 0.7f, mz);
        glVertex3f(0,1,0); glVertex3f(cosf(a1),0,sinf(a1)); glVertex3f(cosf(a0),0,sinf(a0));
    }
    glEnd();
    glPopMatrix();
    glPushMatrix(); glTranslatef(0, 0.55f, 1.01f); glScalef(0.6f, 1.1f, 0.05f); col(0.35f, 0.2f, 0.12f); glCallList(L_CUBE); glPopMatrix();
    glPushMatrix(); glTranslatef(0.75f, 1.2f, 1.01f); glScalef(0.45f, 0.45f, 0.05f); col(1.0f, 0.85f, 0.35f); glCallList(L_CUBE); glPopMatrix();
    glPopMatrix();

#if THEME == 1
    /* moon and stars */
    glDisable(GL_LIGHTING);
    glPushMatrix(); glTranslatef(-18, 16, -38); glScalef(4, 4, 4); col(1.0f, 0.95f, 0.75f); glCallList(L_SPHERE); glPopMatrix();
    for (int k = 0; k < 40; k++) {
        float a = k * 2.399f, e = 0.25f + 0.6f * ((k * 37) % 100) / 100.0f;
        glPushMatrix(); glTranslatef(cosf(a)*50*cosf(e), 50*sinf(e), sinf(a)*50*cosf(e));
        glScalef(0.25f, 0.25f, 0.25f); col(1, 1, 0.9f); glCallList(L_CUBE); glPopMatrix();
    }
    glEnable(GL_LIGHTING);
#endif
    /* stepping blocks */
    for (int k = 0; k < 4; k++) {
        glPushMatrix();
        glTranslatef(4.5f + k*1.1f, 0.3f + k*0.45f + hfield(4.5f,4), 4.0f - k*0.8f);
        col(k&1 ? 0.95f : 0.35f, k&1 ? 0.72f : 0.70f, k&1 ? 0.25f : 0.95f);
        glScalef(0.9f, 0.6f + k*0.9f, 0.9f);
        glTranslatef(0, -0.5f, 0);
        glCallList(L_CUBE);
        glPopMatrix();
    }

    for (int t = 0; t < NTREES; t++) {
        glPushMatrix();
        glTranslatef(tree_x[t], hfield(tree_x[t], tree_z[t]) - 0.05f, tree_z[t]);
        glScalef(tree_s[t], tree_s[t], tree_s[t]);
        glCallList(L_TREE);
        glPopMatrix();
    }
}

static void build_tree(void)
{
#if THEME == 2
    col(0.30f, 0.62f, 0.35f);
    glPushMatrix(); glScalef(0.25f, 1.9f, 0.25f); glCallList(L_CYL); glPopMatrix();
    glPushMatrix(); glTranslatef(0, 1.9f, 0); glScalef(0.25f, 0.25f, 0.25f); glCallList(L_SPHERE); glPopMatrix();
    for (int s = -1; s <= 1; s += 2) {
        glPushMatrix(); glTranslatef(0.42f*s, 0.8f + 0.2f*s, 0); glScalef(0.17f, 0.7f, 0.17f); glCallList(L_CYL); glPopMatrix();
        glPushMatrix(); glTranslatef(0.21f*s, 0.85f + 0.2f*s, 0); glRotatef(90, 0, 0, 1); glScalef(0.15f, 0.25f, 0.15f); glTranslatef(0, -0.5f, 0); glCallList(L_CYL); glPopMatrix();
        glPushMatrix(); glTranslatef(0.42f*s, 1.5f + 0.2f*s, 0); glScalef(0.17f, 0.17f, 0.17f); glCallList(L_SPHERE); glPopMatrix();
    }
    return;
#endif
    glPushMatrix(); glScalef(0.22f, 1.2f, 0.22f); col(0.50f, 0.32f, 0.18f); glCallList(L_CYL); glPopMatrix();
    glPushMatrix(); glTranslatef(0, 0.9f, 0); glScalef(1.0f, 1.3f, 1.0f); col(0.16f, 0.55f, 0.32f); glCallList(L_CONE); glPopMatrix();
    glPushMatrix(); glTranslatef(0, 1.7f, 0); glScalef(0.75f, 1.1f, 0.75f); col(0.20f, 0.64f, 0.36f); glCallList(L_CONE); glPopMatrix();
}

static void build_coin(void)
{
    glPushMatrix(); glRotatef(90, 1, 0, 0); glTranslatef(0, -0.06f, 0); glScalef(0.35f, 0.12f, 0.35f);
    col(1.0f, 0.78f, 0.15f); glCallList(L_CYL); glPopMatrix();
}

static void draw_hero(float t, float moving)
{
    /* Pip: a round little den critter */
    float bob = moving > 0 ? fabsf(sinf(t * 10)) * 0.12f : sinf(t * 2) * 0.03f;
    float swing = moving > 0 ? sinf(t * 10) * 35 : 0;
    glPushMatrix();
    glTranslatef(0, bob, 0);
    /* feet */
    for (int s = -1; s <= 1; s += 2) {
        glPushMatrix(); glTranslatef(0.22f*s, 0.12f, 0); glRotatef(swing*s, 1, 0, 0); glTranslatef(0,0,0.08f);
        glScalef(0.16f, 0.12f, 0.24f); col(0.95f, 0.55f, 0.20f); glCallList(L_SPHERE); glPopMatrix();
    }
    /* body */
    glPushMatrix(); glTranslatef(0, 0.62f, 0); glScalef(0.48f, 0.5f, 0.44f); col(0.37f, 0.74f, 0.70f); glCallList(L_SPHERE); glPopMatrix();
    /* belly */
    glPushMatrix(); glTranslatef(0, 0.58f, 0.25f); glScalef(0.3f, 0.32f, 0.22f); col(0.98f, 0.92f, 0.78f); glCallList(L_SPHERE); glPopMatrix();
    /* arms */
    for (int s = -1; s <= 1; s += 2) {
        glPushMatrix(); glTranslatef(0.46f*s, 0.68f, 0); glRotatef(-swing*s, 1, 0, 0); glRotatef(20*s, 0, 0, 1);
        glTranslatef(0, -0.15f, 0); glScalef(0.11f, 0.22f, 0.11f); col(0.37f, 0.74f, 0.70f); glCallList(L_SPHERE); glPopMatrix();
    }
    /* head */
    glPushMatrix(); glTranslatef(0, 1.32f, 0.02f);
    glPushMatrix(); glScalef(0.42f, 0.38f, 0.40f); col(0.40f, 0.78f, 0.74f); glCallList(L_SPHERE); glPopMatrix();
    /* ears */
    for (int s = -1; s <= 1; s += 2) {
        glPushMatrix(); glTranslatef(0.26f*s, 0.32f, -0.02f); glRotatef(-18*s, 0, 0, 1);
        glScalef(0.16f, 0.24f, 0.10f); col(0.40f, 0.78f, 0.74f); glCallList(L_SPHERE); glPopMatrix();
        glPushMatrix(); glTranslatef(0.26f*s, 0.33f, 0.05f); glRotatef(-18*s, 0, 0, 1);
        glScalef(0.09f, 0.15f, 0.05f); col(0.97f, 0.62f, 0.62f); glCallList(L_SPHERE); glPopMatrix();
    }
    /* eyes */
    for (int s = -1; s <= 1; s += 2) {
        glPushMatrix(); glTranslatef(0.15f*s, 0.05f, 0.34f); glScalef(0.08f, 0.11f, 0.05f); col(0.08f, 0.08f, 0.15f); glCallList(L_SPHERE); glPopMatrix();
        glPushMatrix(); glTranslatef(0.13f*s + 0.02f, 0.09f, 0.38f); glScalef(0.03f, 0.03f, 0.02f); col(1, 1, 1); glCallList(L_SPHERE); glPopMatrix();
    }
    /* nose + gold scarf */
    glPushMatrix(); glTranslatef(0, -0.06f, 0.39f); glScalef(0.07f, 0.05f, 0.05f); col(0.25f, 0.15f, 0.20f); glCallList(L_SPHERE); glPopMatrix();
    glPopMatrix();
    glPushMatrix(); glTranslatef(0, 1.0f, 0); glScalef(0.42f, 0.09f, 0.40f); glTranslatef(0,-0.5f,0); col(0.91f, 0.70f, 0.29f); glCallList(L_CYL); glPopMatrix();
    glPopMatrix();
}

static void make_lists(void)
{
    L_SPHERE = glGenLists(7);
    L_CUBE = L_SPHERE + 1; L_CONE = L_SPHERE + 2; L_CYL = L_SPHERE + 3;
    L_TREE = L_SPHERE + 4; L_COIN = L_SPHERE + 5; L_WORLD = L_SPHERE + 6;
    glNewList(L_SPHERE, GL_COMPILE); build_sphere(8, 12); glEndList();
    glNewList(L_CUBE, GL_COMPILE); build_cube(); glEndList();
    glNewList(L_CONE, GL_COMPILE); build_cyl(10, 1.0f, 0.0f); glEndList();
    glNewList(L_CYL, GL_COMPILE); build_cyl(12, 1.0f, 1.0f); glEndList();
    glNewList(L_TREE, GL_COMPILE); build_tree(); glEndList();
    glNewList(L_COIN, GL_COMPILE); build_coin(); glEndList();
    glNewList(L_WORLD, GL_COMPILE); build_world(); glEndList();
}

static void reset_coins(void)
{
    for (int i = 0; i < NCOINS; i++) {
        float a = 2 * PI * i / NCOINS;
        coin_x[i] = cosf(a) * 5.0f; coin_z[i] = sinf(a) * 5.0f;
        coin_y[i] = hfield(coin_x[i], coin_z[i]) + 0.8f;
        coin_taken[i] = false;
    }
    coins_got = 0;
}

int main(void)
{
    display_init(RESOLUTION_320x240, DEPTH_16_BPP, 3, GAMMA_NONE, FILTERS_RESAMPLE_ANTIALIAS_DEDITHER);
    rdpq_init();
    gl_init();
    joypad_init();
    font = rdpq_font_load_builtin(FONT_BUILTIN_DEBUG_VAR);
    rdpq_text_register_font(1, font);

    float aspect = (float)display_get_width() / (float)display_get_height();
    glMatrixMode(GL_PROJECTION); glLoadIdentity();
    glFrustum(-0.5f*aspect, 0.5f*aspect, -0.5f, 0.5f, 1.0f, 120.0f);
    glMatrixMode(GL_MODELVIEW); glLoadIdentity();

    GLfloat amb[] = {AMB, 1};
    glLightModelfv(GL_LIGHT_MODEL_AMBIENT, amb);
    GLfloat dif[] = {DIF, 1};
    glLightfv(GL_LIGHT0, GL_DIFFUSE, dif);
    glEnable(GL_LIGHT0);
    glEnable(GL_COLOR_MATERIAL);
    glColorMaterial(GL_FRONT_AND_BACK, GL_AMBIENT_AND_DIFFUSE);
    GLfloat fogc[] = {SKY, 1};
    glFogfv(GL_FOG_COLOR, fogc);
    #if THEME == 1
    glFogf(GL_FOG_START, 45); glFogf(GL_FOG_END, 140);
#else
    glFogf(GL_FOG_START, 18); glFogf(GL_FOG_END, 60);
#endif
    glShadeModel(GL_SMOOTH);

    make_lists();
    reset_coins();

    int idle = 0;
    while (1) {
        joypad_poll();
        joypad_inputs_t in = joypad_get_inputs(JOYPAD_PORT_1);
        joypad_buttons_t pr = joypad_get_buttons_pressed(JOYPAD_PORT_1);
        float sx = in.stick_x / 80.0f, sy = in.stick_y / 80.0f;
        if (in.btn.d_left) sx = -1;
        if (in.btn.d_right) sx = 1;
        if (in.btn.d_up) sy = 1;
        if (in.btn.d_down) sy = -1;
        if (fabsf(sx) < 0.1f) sx = 0;
        if (fabsf(sy) < 0.1f) sy = 0;
        if (pr.c_left) camyaw += 0.4f;
        if (pr.c_right) camyaw -= 0.4f;
        float moving = 0;
        ptime += 1.0f / 30.0f;
        if (sx != 0 || sy != 0) {
            idle = 0;
            float mx = sx * cosf(camyaw) + -sy * sinf(camyaw);
            float mz = -sy * cosf(camyaw) - sx * sinf(camyaw);
            px += mx * 0.12f; pz += mz * 0.12f;
            pyaw = atan2f(mx, mz);
            moving = 1;
        } else if (++idle > 90) {
            /* attract mode: Pip strolls the path collecting coins */
            float a = ptime * 0.35f;
            float nx = cosf(a) * 5.0f, nz = sinf(a) * 5.0f;
            pyaw = atan2f(nx - px, nz - pz);
            px = nx; pz = nz; moving = 1;
        }
        float d = sqrtf(px*px + pz*pz);
        if (d > 10) { px *= 10/d; pz *= 10/d; }
        if ((pr.a) && hop <= 0) hopv = 0.22f;
        hop += hopv; hopv -= 0.02f;
        if (hop < 0) { hop = 0; hopv = 0; }
        if (pr.start) reset_coins();
        float py = hfield(px, pz) + hop;
        for (int i = 0; i < NCOINS; i++) {
            if (coin_taken[i]) continue;
            float dx = coin_x[i]-px, dz = coin_z[i]-pz;
            if (dx*dx + dz*dz < 0.5f) { coin_taken[i] = true; coins_got++; }
        }
        if (coins_got == NCOINS) reset_coins();

        surface_t *disp = display_get();
        surface_t *zbuf = display_get_zbuf();
        rdpq_attach(disp, zbuf);
        gl_context_begin();
        glClearColor(SKY, 1);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);

        glMatrixMode(GL_MODELVIEW); glLoadIdentity();
        float cx = px - sinf(camyaw) * 7.5f, cz = pz + cosf(camyaw) * 7.5f;
        gluLookAt(cx, py + 4.2f, cz, px, py + 1.0f, pz, 0, 1, 0);
        GLfloat lp[] = {0.4f, 1.0f, 0.6f, 0};
        glLightfv(GL_LIGHT0, GL_POSITION, lp);

        glEnable(GL_DEPTH_TEST); glEnable(GL_CULL_FACE); glEnable(GL_LIGHTING); glEnable(GL_NORMALIZE);
        glEnable(GL_FOG);
        glCallList(L_WORLD);

        for (int i = 0; i < NCOINS; i++) {
            if (coin_taken[i]) continue;
            glPushMatrix();
            glTranslatef(coin_x[i], coin_y[i] + 0.12f*sinf(ptime*3 + i), coin_z[i]);
            glRotatef(ptime * 120 + i * 30, 0, 1, 0);
            glCallList(L_COIN);
            glPopMatrix();
        }
        /* blob shadow */
        glDisable(GL_LIGHTING);
        glPushMatrix(); glTranslatef(px, hfield(px,pz) + 0.03f, pz); glScalef(0.55f, 0.01f, 0.5f);
        col(0.22f, 0.45f, 0.20f); glCallList(L_SPHERE); glPopMatrix();
        glEnable(GL_LIGHTING);

        glPushMatrix();
        glTranslatef(px, py, pz);
        glRotatef(pyaw * 180 / PI, 0, 1, 0);
        draw_hero(ptime, moving);
        glPopMatrix();
        glDisable(GL_FOG);
        gl_context_end();

        /* HUD */
        rdpq_set_mode_standard();
        rdpq_mode_combiner(RDPQ_COMBINER_FLAT);
        rdpq_set_prim_color(RGBA32(17, 21, 46, 255));
        rdpq_fill_rectangle(12, 12, 96, 30);
        rdpq_set_prim_color(RGBA32(232, 178, 74, 255));
        rdpq_fill_rectangle(18, 16, 28, 26);
        rdpq_text_printf(NULL, 1, 34, 25, "x %d / %d", coins_got, NCOINS);
        rdpq_detach_show();
    }
}
