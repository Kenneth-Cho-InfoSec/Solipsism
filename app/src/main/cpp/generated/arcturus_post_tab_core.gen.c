
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <inttypes.h>
#include <math.h>
#include <pthread.h>
#include <unistd.h>
#include <limits.h>
#include <sys/wait.h>

static int32_t v_f2i32(double v) {
    if (isnan(v)) return 0;
    if (v <= -2147483648.0) return INT32_MIN;
    if (v >= 2147483648.0) return INT32_MAX;
    return (int32_t)v;
}
static int64_t v_f2i64(double v) {
    if (isnan(v)) return 0;
    if (v <= -9223372036854775808.0) return INT64_MIN;
    if (v >= 9223372036854775808.0) return INT64_MAX;
    return (int64_t)v;
}

static double vsqrt_builtin(double x) {
    if (x != x || x == 1.0 / 0.0) return x;
    if (x < 0.0) return 0.0 / 0.0;
    if (x == 0.0) return x;
    return sqrt(x);
}

static void *valloc_or_abort(size_t n) {
    void *p = malloc(n);
    if (!p) { fprintf(stderr, "alloc error\n"); abort(); }
    return p;
}

typedef struct { char *s; int64_t len; } VStr;

static VStr vstr_from_c(const char *c) {
    size_t n = strlen(c);
    char *p = (char *)malloc(n + 1);
    if (!p) { fprintf(stderr, "alloc error\n"); abort(); }
    memcpy(p, c, n + 1);
    return (VStr){p, (int64_t)n};
}
/* Length-aware literal constructor: embedded NUL bytes are preserved. */
static VStr vstr_from_bytes(const char *c, int64_t n) {
    if (n < 0) { fprintf(stderr, "alloc error\n"); abort(); }
    char *p = (char *)malloc((size_t)n + 1);
    if (!p) { fprintf(stderr, "alloc error\n"); abort(); }
    if (n > 0) memcpy(p, c, (size_t)n);
    p[n] = '\0';
    return (VStr){p, n};
}
static void vstr_free(VStr *v) {
    if (v->s) { free(v->s); v->s = NULL; v->len = 0; }
}
static VStr vstr_clone(VStr v) {
    if (!v.s) return (VStr){NULL, 0};
    char *p = (char *)malloc((size_t)v.len + 1);
    if (!p) { fprintf(stderr, "alloc error\n"); abort(); }
    memcpy(p, v.s, (size_t)v.len + 1);
    return (VStr){p, v.len};
}
static VStr vstr_concat(VStr a, VStr b) {
    int64_t alen = a.s ? a.len : 0, blen = b.s ? b.len : 0;
    char *p = (char *)malloc((size_t)(alen + blen) + 1);
    if (!p) { fprintf(stderr, "alloc error\n"); abort(); }
    if (alen) memcpy(p, a.s, (size_t)alen);
    if (blen) memcpy(p + alen, b.s, (size_t)blen);
    p[alen + blen] = '\0';
    return (VStr){p, alen + blen};
}
static int vstr_eq(VStr a, VStr b) {
    int64_t alen = a.s ? a.len : 0, blen = b.s ? b.len : 0;
    if (alen != blen) return 0;
    if (alen == 0) return 1;
    return memcmp(a.s, b.s, (size_t)alen) == 0;
}
/// M2 lexicographic order (byte-wise; shorter prefix sorts first).
static int vstr_lt(VStr a, VStr b) {
    int64_t alen = a.s ? a.len : 0, blen = b.s ? b.len : 0;
    int64_t n = alen < blen ? alen : blen;
    if (n > 0) {
        int c = memcmp(a.s, b.s, (size_t)n);
        if (c != 0) return c < 0;
    }
    return alen < blen;
}
/// J1 conversions + string kernels (all allocate fresh owned values).
static VStr vstr_from_i32(int32_t v) {
    char buf[32];
    snprintf(buf, sizeof buf, "%" PRId32, v);
    return vstr_from_c(buf);
}
static VStr vstr_from_i64(int64_t v) {
    char buf[32];
    snprintf(buf, sizeof buf, "%" PRId64, v);
    return vstr_from_c(buf);
}
static VStr vstr_from_f64(double v) {
    char buf[32];
    snprintf(buf, sizeof buf, "%.17g", v);
    return vstr_from_c(buf);
}
static VStr vstr_from_bool(int v) {
    return vstr_from_c(v ? "true" : "false");
}
/// Scripting subprocess + environment reads (std::sys): `vsys_run`
/// inherits stdio and returns the exit status; `vsys_capture` returns
/// stdout up to 1MB (stderr inherits); missing env names are `None`.
static int64_t vsys_run(VStr cmd) {
    if (!cmd.s) return 127;
    int rc = system(cmd.s);
    if (rc == -1) return 127;
    if (WIFEXITED(rc)) return (int64_t)WEXITSTATUS(rc);
    return 125;
}
static VStr vsys_capture(VStr cmd) {
    if (!cmd.s) return (VStr){NULL, 0};
    FILE *p = popen(cmd.s, "r");
    if (!p) return (VStr){NULL, 0};
    size_t cap = (size_t)1 << 20, n = 0;
    char *buf = (char *)malloc(cap + 1);
    if (!buf) { fprintf(stderr, "alloc error\n"); abort(); }
    size_t r;
    while ((r = fread(buf + n, 1, cap - n, p)) > 0) {
        n += r;
        if (n == cap) break;
    }
    pclose(p);
    buf[n] = '\0';
    return (VStr){buf, (int64_t)n};
}
static VStr vsys_cwd(void) {
    char buf[4096];
    if (!getcwd(buf, sizeof buf)) return (VStr){NULL, 0};
    return vstr_from_c(buf);
}
static VStr vstr_trim(VStr v) {
    int64_t a = 0, b = v.s ? v.len : 0;
    while (a < b && (v.s[a] == ' ' || v.s[a] == '\t' || v.s[a] == '\n' || v.s[a] == '\r')) a++;
    while (b > a && (v.s[b - 1] == ' ' || v.s[b - 1] == '\t' || v.s[b - 1] == '\n' || v.s[b - 1] == '\r')) b--;
    char *p = (char *)malloc((size_t)(b - a) + 1);
    if (!p) { fprintf(stderr, "alloc error\n"); abort(); }
    if (b > a) memcpy(p, v.s + a, (size_t)(b - a));
    p[b - a] = '\0';
    return (VStr){p, b - a};
}
/// J5 xoshiro256++ (Blackman & Vigna 2021, public domain reference structure:
/// rotl/add-xor-shift/xor-rotate; seeded here via splitmix64). All state is
/// the inline `s[4]` array: `VRng` is `Copy` (256-bit memcpy, same choice as
/// Rust's `rand_xoshiro`), so assignment forks the stream. Unsigned
/// arithmetic is modular by definition (`-fwrapv` covers signed paths).
typedef struct { uint64_t s[4]; } VRng;
static inline uint64_t vrotl(const uint64_t x, int k) {
    return (x << k) | (x >> (64 - k));
}
static uint64_t vsplitmix64(uint64_t *x) {
    uint64_t z = (*x += 0x9e3779b97f4a7c15ULL);
    z = (z ^ (z >> 30)) * 0xbf58476d1ce4e5b9ULL;
    z = (z ^ (z >> 27)) * 0x94d049bb133111ebULL;
    return z ^ (z >> 31);
}
static VRng vrng_seeded(uint64_t seed) {
    VRng r;
    uint64_t x = seed;
    for (int i = 0; i < 4; i++) r.s[i] = vsplitmix64(&x);
    if (!r.s[0] && !r.s[1] && !r.s[2] && !r.s[3]) r.s[0] = 1;
    return r;
}
static uint64_t vrng_next(VRng *r) {
    const uint64_t result = vrotl(r->s[0] + r->s[3], 23) + r->s[0];
    const uint64_t t = r->s[1] << 17;
    r->s[2] ^= r->s[0];
    r->s[3] ^= r->s[1];
    r->s[1] ^= r->s[2];
    r->s[0] ^= r->s[3];
    r->s[2] ^= t;
    r->s[3] = vrotl(r->s[3], 45);
    return result;
}
static double vrng_next_f64(VRng *r) {
    return (double)(vrng_next(r) >> 11) * (1.0 / 9007199254740992.0);
}
static int64_t vrng_next_int(VRng *r, int64_t n) {
    if (n <= 0) { fprintf(stderr, "rng range must be positive\n"); abort(); }
    return (int64_t)(vrng_next(r) % (uint64_t)n);
}
/// Element formatters (no trailing newline; composite `vfmt_` helpers call
/// these per element, and top-level `vprint_` wraps them with `"\n"`).
static void vfmt_i32(int32_t v) { printf("%" PRId32, v); }
static void vfmt_i64(int64_t v) { printf("%" PRId64, v); }
static void vfmt_f64(double v) { printf("%.17g", v); }
static void vfmt_bool(int v) { printf("%s", v ? "true" : "false"); }
static void vfmt_str(VStr v) {
    if (v.s) fwrite(v.s, 1, (size_t)v.len, stdout);
}
static void vprint_i32(int32_t v) { vfmt_i32(v); printf("\n"); }
static void vprint_i64(int64_t v) { vfmt_i64(v); printf("\n"); }
static void vprint_f64(double v) { vfmt_f64(v); printf("\n"); }
static void vprint_bool(int v) { vfmt_bool(v); printf("\n"); }
static void vprint_str(VStr v) { vfmt_str(v); printf("\n"); }

typedef struct { VStr *fields; int64_t nfields, capfields; } VCsvRow;
typedef struct { VCsvRow *rows; int64_t nrows, caprows; } VCsvTable;
typedef struct { int64_t *rows; int64_t n, cap; } VBadRows;
typedef struct { VStr text; VStr err; int has_err; } VFileOut;
static void vcsv_row_push_field(VCsvRow *r, char *p, int64_t len) {
    if (r->nfields == r->capfields) {
        int64_t ncap = r->capfields ? r->capfields * 2 : 4;
        VStr *nd = (VStr *)realloc(r->fields, (size_t)ncap * sizeof(VStr));
        if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
        r->fields = nd; r->capfields = ncap;
    }
    r->fields[r->nfields++] = (VStr){p, len};
}
static void vcsv_table_push_row(VCsvTable *t, VCsvRow r) {
    if (t->nrows == t->caprows) {
        int64_t ncap = t->caprows ? t->caprows * 2 : 4;
        VCsvRow *nd = (VCsvRow *)realloc(t->rows, (size_t)ncap * sizeof(VCsvRow));
        if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
        t->rows = nd; t->caprows = ncap;
    }
    t->rows[t->nrows++] = r;
}
static void vbad_push(VBadRows *b, int64_t r) {
    if (b->n == b->cap) {
        int64_t ncap = b->cap ? b->cap * 2 : 4;
        int64_t *nd = (int64_t *)realloc(b->rows, (size_t)ncap * sizeof(int64_t));
        if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
        b->rows = nd; b->cap = ncap;
    }
    b->rows[b->n++] = r;
}
static void vcsv_free_row(VCsvRow *r) {
    for (int64_t j = 0; j < r->nfields; j++) free(r->fields[j].s);
    free(r->fields); r->fields = NULL; r->nfields = r->capfields = 0;
}
static void vcsv_free_table(VCsvTable *t) {
    for (int64_t i = 0; i < t->nrows; i++) {
        VCsvRow *r = &t->rows[i];
        for (int64_t j = 0; j < r->nfields; j++) free(r->fields[j].s);
        free(r->fields);
    }
    free(t->rows); t->rows = NULL; t->nrows = t->caprows = 0;
}
// K2: FNV-1a 64 over string bytes (content hash for provenance).
static int64_t v_hash_str(VStr s) {
    uint64_t h = 14695981039346656037ULL;
    int64_t n = (s.s && s.len > 0) ? s.len : 0;
    for (int64_t i = 0; i < n; i++) {
        h ^= (uint64_t)((unsigned char)s.s[i]);
        h *= 1099511628211ULL;
    }
    return (int64_t)h;
}
static VFileOut v_read_file(VStr path) {    VFileOut o = {{NULL, 0}, {NULL, 0}, 0};
    if (!path.s || path.len == 0) { o.err = vstr_from_c("empty path"); o.has_err = 1; return o; }
    FILE *f = fopen(path.s, "rb");
    if (!f) {
        VStr pre = vstr_from_c("cannot open file: ");
        o.err = vstr_concat(pre, path);
        vstr_free(&pre);
        o.has_err = 1;
        return o;
    }
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); o.err = vstr_from_c("cannot seek file"); o.has_err = 1; return o; }
    long n = ftell(f);
    if (n < 0) { fclose(f); o.err = vstr_from_c("cannot size file"); o.has_err = 1; return o; }
    rewind(f);
    char *p = (char *)malloc((size_t)n + 1);
    if (!p) { fclose(f); fprintf(stderr, "alloc error\n"); abort(); }
    size_t got = fread(p, 1, (size_t)n, f);
    fclose(f);
    p[got] = '\0';
    o.text = (VStr){p, (int64_t)got};
    return o;
}
static VFileOut v_read_file_limit(VStr path, int64_t max_bytes) {
    VFileOut o = {{NULL, 0}, {NULL, 0}, 0};
    if (!path.s || path.len == 0) { o.err = vstr_from_c("empty path"); o.has_err = 1; return o; }
    if (max_bytes < 0) { o.err = vstr_from_c("negative max bytes"); o.has_err = 1; return o; }
    FILE *f = fopen(path.s, "rb");
    if (!f) {
        VStr pre = vstr_from_c("cannot open file: ");
        o.err = vstr_concat(pre, path);
        vstr_free(&pre);
        o.has_err = 1;
        return o;
    }
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); o.err = vstr_from_c("cannot seek file"); o.has_err = 1; return o; }
    long n = ftell(f);
    if (n < 0) { fclose(f); o.err = vstr_from_c("cannot size file"); o.has_err = 1; return o; }
    if ((int64_t)n > max_bytes) { fclose(f); o.err = vstr_from_c("file exceeds max bytes"); o.has_err = 1; return o; }
    rewind(f);
    char *p = (char *)malloc((size_t)n + 1);
    if (!p) { fclose(f); fprintf(stderr, "alloc error\n"); abort(); }
    size_t got = fread(p, 1, (size_t)n, f);
    fclose(f);
    p[got] = '\0';
    o.text = (VStr){p, (int64_t)got};
    return o;
}
static void vcsv_buf_put(char **buf, int64_t *bcap, int64_t *blen, char c) {
    if (*blen + 1 >= *bcap) {
        *bcap *= 2;
        char *nb = (char *)realloc(*buf, (size_t)*bcap);
        if (!nb) { fprintf(stderr, "alloc error\n"); abort(); }
        *buf = nb;
    }
    (*buf)[(*blen)++] = c;
}
static VStr vcsv_buf_take(char **buf, int64_t *blen) {
    char *p = (char *)malloc((size_t)*blen + 1);
    if (!p) { fprintf(stderr, "alloc error\n"); abort(); }
    if (*blen) memcpy(p, *buf, (size_t)*blen);
    p[*blen] = '\0';
    VStr f = {p, *blen};
    *blen = 0;
    return f;
}
static VStr vcsv_err(int64_t rec_line, const char *reason) {
    char num[32];
    snprintf(num, sizeof num, "%lld", (long long)rec_line);
    VStr a = vstr_from_c("row ");
    VStr b = vstr_from_c(num);
    VStr c = vstr_from_c(": ");
    VStr d = vstr_from_c(reason);
    VStr ab = vstr_concat(a, b);
    VStr cd = vstr_concat(c, d);
    VStr m = vstr_concat(ab, cd);
    vstr_free(&a); vstr_free(&b); vstr_free(&c);
    vstr_free(&d); vstr_free(&ab); vstr_free(&cd);
    return m;
}
// RFC 4180 parse. mode 0 = strict (stop at first bad record, report);
// mode 1 = lenient (drop the bad record, log its line, resync past it).
// Returns 0 when input is consumed; strict-malformed returns the record
// start line with *emsg set (caller frees the partial table + buffer).
static int64_t vcsv_run(VCsvTable *t, VBadRows *bad, const char *s, int64_t n, int mode, VStr *emsg) {
    int64_t bcap = 64;
    char *buf = (char *)malloc((size_t)bcap);
    if (!buf) { fprintf(stderr, "alloc error\n"); abort(); }
    int64_t blen = 0;
    VCsvRow row = {NULL, 0, 0};
    int in_q = 0, started = 0, closed = 0, row_has = 0;
    int64_t line = 1, rec_line = 1;
    int64_t i = 0;
    int done = 0;
    while (!done) {
        char c = (i < n) ? s[i] : '\0';
        int at_end = (i >= n);
        if (in_q) {
            if (c == '"') {
                if (!at_end && i + 1 < n && s[i + 1] == '"') {
                    vcsv_buf_put(&buf, &bcap, &blen, '"');
                    i += 2;
                } else { in_q = 0; closed = 1; i++; }
            } else if (at_end) {
                if (mode == 0) {
                    vcsv_free_row(&row); vcsv_free_table(t); free(buf);
                    *emsg = vcsv_err(rec_line, "unterminated quoted field");
                    return rec_line;
                }
                if (bad) vbad_push(bad, rec_line);
                vcsv_free_row(&row); free(buf);
                return 0;
            } else {
                vcsv_buf_put(&buf, &bcap, &blen, c);
                if (c == '\n') line++;
                i++;
            }
        } else if (c == '"') {
            if (started) goto malformed_stray;
            in_q = 1; started = 1; i++;
        } else if (c == ',') {
            VStr f = vcsv_buf_take(&buf, &blen);
            vcsv_row_push_field(&row, f.s, f.len);
            started = 0; closed = 0; row_has = 1; i++;
        } else if (c == '\n' || c == '\r' || at_end) {
            if (at_end && !started && blen == 0 && !row_has) { done = 1; }
            else {
                VStr f = vcsv_buf_take(&buf, &blen);
                vcsv_row_push_field(&row, f.s, f.len);
                vcsv_table_push_row(t, row);
                row.fields = NULL; row.nfields = row.capfields = 0;
                started = 0; closed = 0; row_has = 0;
                if (at_end) { done = 1; }
                else {
                    if (c == '\r' && i + 1 < n && s[i + 1] == '\n') i++;
                    line++; rec_line = line; i++;
                }
            }
        } else {
            if (closed) goto malformed_after;
            vcsv_buf_put(&buf, &bcap, &blen, c);
            started = 1; i++;
        }
        continue;
malformed_stray:
        if (mode == 0) {
            vcsv_free_row(&row); vcsv_free_table(t); free(buf);
            *emsg = vcsv_err(rec_line, "stray quote in unquoted field");
            return rec_line;
        }
        goto skip_record;
malformed_after:
        if (mode == 0) {
            vcsv_free_row(&row); vcsv_free_table(t); free(buf);
            *emsg = vcsv_err(rec_line, "unexpected character after closing quote");
            return rec_line;
        }
skip_record:
        if (bad) vbad_push(bad, rec_line);
        vcsv_free_row(&row);
        row.fields = NULL; row.nfields = row.capfields = 0;
        blen = 0; in_q = 0; started = 0; closed = 0; row_has = 0;
        while (i < n && s[i] != '\n') i++;
        if (i < n) { i++; line++; }
        rec_line = line;
    }
    free(buf);
    return 0;
}
static void vjson_skip_ws(const char *s, int64_t n, int64_t *i, int64_t *line) {
    while (*i < n && (s[*i] == ' ' || s[*i] == '\t' || s[*i] == '\n' || s[*i] == '\r')) {
        if (s[*i] == '\n') (*line)++;
        (*i)++;
    }
}
static VStr vjson_err(int64_t off, const char *reason) {
    char num[32];
    snprintf(num, sizeof num, "%lld", (long long)off);
    VStr a = vstr_from_c("offset ");
    VStr b = vstr_from_c(num);
    VStr c = vstr_from_c(": ");
    VStr d = vstr_from_c(reason);
    VStr ab = vstr_concat(a, b);
    VStr cd = vstr_concat(c, d);
    VStr m = vstr_concat(ab, cd);
    vstr_free(&a); vstr_free(&b); vstr_free(&c);
    vstr_free(&d); vstr_free(&ab); vstr_free(&cd);
    return m;
}
static void vjson_push_utf8(char **buf, int64_t *bcap, int64_t *blen, unsigned cp) {
    if (cp < 0x80) { vcsv_buf_put(buf, bcap, blen, (char)cp); }
    else if (cp < 0x800) {
        vcsv_buf_put(buf, bcap, blen, (char)(0xC0 | (cp >> 6)));
        vcsv_buf_put(buf, bcap, blen, (char)(0x80 | (cp & 0x3F)));
    } else if (cp < 0x10000) {
        vcsv_buf_put(buf, bcap, blen, (char)(0xE0 | (cp >> 12)));
        vcsv_buf_put(buf, bcap, blen, (char)(0x80 | ((cp >> 6) & 0x3F)));
        vcsv_buf_put(buf, bcap, blen, (char)(0x80 | (cp & 0x3F)));
    } else {
        vcsv_buf_put(buf, bcap, blen, (char)(0xF0 | (cp >> 18)));
        vcsv_buf_put(buf, bcap, blen, (char)(0x80 | ((cp >> 12) & 0x3F)));
        vcsv_buf_put(buf, bcap, blen, (char)(0x80 | ((cp >> 6) & 0x3F)));
        vcsv_buf_put(buf, bcap, blen, (char)(0x80 | (cp & 0x3F)));
    }
}
// One backslash escape at s[*i] (must be '\\'); advances past it.
// Returns 0 on malformed escape. Surrogate pairs combine; lone
// surrogates and out-of-range values become U+FFFD.
static int vjson_hex(const char *s, int64_t n, int64_t i, unsigned *out);
static int vjson_escape(char **buf, int64_t *bcap, int64_t *blen, const char *s, int64_t n, int64_t *i) {
    char e = s[*i + 1];
    if (e == '"' || e == '\\' || e == '/') { vcsv_buf_put(buf, bcap, blen, e); *i += 2; return 1; }
    if (e == 'n') { vcsv_buf_put(buf, bcap, blen, '\n'); *i += 2; return 1; }
    if (e == 't') { vcsv_buf_put(buf, bcap, blen, '\t'); *i += 2; return 1; }
    if (e == 'r') { vcsv_buf_put(buf, bcap, blen, '\r'); *i += 2; return 1; }
    if (e == 'b') { vcsv_buf_put(buf, bcap, blen, '\b'); *i += 2; return 1; }
    if (e == 'f') { vcsv_buf_put(buf, bcap, blen, '\f'); *i += 2; return 1; }
    if (e == 'u') {
        unsigned cp;
        if (!vjson_hex(s, n, *i + 2, &cp)) return 0;
        *i += 6;
        if (cp >= 0xD800 && cp <= 0xDBFF && *i + 1 < n && s[*i] == '\\' && s[*i + 1] == 'u') {
            unsigned lo;
            if (vjson_hex(s, n, *i + 2, &lo) && lo >= 0xDC00 && lo <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                *i += 6;
            } else { cp = 0xFFFD; }
        } else if (cp >= 0xD800 && cp <= 0xDFFF) { cp = 0xFFFD; }
        if (cp > 0x10FFFF) cp = 0xFFFD;
        vjson_push_utf8(buf, bcap, blen, cp);
        return 1;
    }
    return 0;
}
static int vjson_hex(const char *s, int64_t n, int64_t i, unsigned *out) {
    if (i + 4 > n) return 0;
    unsigned v = 0;
    for (int k = 0; k < 4; k++) {
        char c = s[i + k];
        v *= 16;
        if (c >= '0' && c <= '9') v += (unsigned)(c - '0');
        else if (c >= 'a' && c <= 'f') v += (unsigned)(c - 'a' + 10);
        else if (c >= 'A' && c <= 'F') v += (unsigned)(c - 'A' + 10);
        else return 0;
    }
    *out = v;
    return 1;
}
// Flat JSON only: top-level array of flat objects with string/number/
// true/false/null values. Row 0 of the table is the key union in first-
// appearance order; missing keys become "". Returns 0 on success, else
// the byte offset+1 with *emsg set.
static int64_t vjson_parse(VCsvTable *t, const char *s, int64_t n, VStr *emsg) {
    int64_t bcap = 64;
    char *buf = (char *)malloc((size_t)bcap);
    if (!buf) { fprintf(stderr, "alloc error\n"); abort(); }
    int64_t blen = 0;
    VCsvRow keys = {NULL, 0, 0};
    int64_t line = 1;
    int64_t i = 0;
    vjson_skip_ws(s, n, &i, &line);
    if (i >= n || s[i] != '[') {
        free(buf);
        *emsg = vjson_err(i, "top level must be an array");
        return i + 1;
    }
    i++;
    int first = 1;
    VCsvRow cur = {NULL, 0, 0};
    int in_obj = 0;
    for (;;) {
        vjson_skip_ws(s, n, &i, &line);
        if (i < n && s[i] == ']') { i++; break; }
        if (!first) {
            if (i >= n || s[i] != ',') goto jfail_comma;
            i++;
            vjson_skip_ws(s, n, &i, &line);
        }
        first = 0;
        if (i >= n || s[i] != '{') goto jfail_obj;
        i++;
        cur.fields = NULL; cur.nfields = cur.capfields = 0;
        in_obj = 1;
        int need_comma = 0;
        for (;;) {
            vjson_skip_ws(s, n, &i, &line);
            if (i < n && s[i] == '}') { i++; break; }
            if (need_comma) {
                if (i >= n || s[i] != ',') goto jfail_comma_in;
                i++;
                vjson_skip_ws(s, n, &i, &line);
            }
            need_comma = 1;
            if (i >= n || s[i] != '"') goto jfail_key;
            i++;
            blen = 0;
            while (i < n && s[i] != '"') {
                if (s[i] == '\\' && i + 1 < n) {
                    if (!vjson_escape(&buf, &bcap, &blen, s, n, &i)) goto jfail_esc;
                } else if (s[i] == '\n') { line++; vcsv_buf_put(&buf, &bcap, &blen, s[i]); i++; }
                else { vcsv_buf_put(&buf, &bcap, &blen, s[i]); i++; }
            }
            if (i >= n) goto jfail_key;
            i++;
            VStr kf = vcsv_buf_take(&buf, &blen);
            int64_t kidx = -1;
            for (int64_t k = 0; k < keys.nfields; k++) {
                if (keys.fields[k].len == kf.len && memcmp(keys.fields[k].s, kf.s, (size_t)kf.len) == 0) { kidx = k; break; }
            }
            if (kidx < 0) {
                vcsv_row_push_field(&keys, kf.s, kf.len);
                kidx = keys.nfields - 1;
                for (int64_t r = 0; r < t->nrows; r++) {
                    while (t->rows[r].nfields < kidx) {
                        char *zp = (char *)malloc(1);
                        if (!zp) { fprintf(stderr, "alloc error\n"); abort(); }
                        zp[0] = '\0';
                        vcsv_row_push_field(&t->rows[r], zp, 0);
                    }
                }
            } else { free(kf.s); }
            while (cur.nfields < kidx) {
                char *zp = (char *)malloc(1);
                if (!zp) { fprintf(stderr, "alloc error\n"); abort(); }
                zp[0] = '\0';
                vcsv_row_push_field(&cur, zp, 0);
            }
            vjson_skip_ws(s, n, &i, &line);
            if (i >= n || s[i] != ':') goto jfail_colon;
            i++;
            vjson_skip_ws(s, n, &i, &line);
            if (i >= n) goto jfail_val;
            if (s[i] == '"') {
                i++;
                blen = 0;
                while (i < n && s[i] != '"') {
                    if (s[i] == '\\' && i + 1 < n) {
                        if (!vjson_escape(&buf, &bcap, &blen, s, n, &i)) goto jfail_esc;
                    } else if (s[i] == '\n') { line++; vcsv_buf_put(&buf, &bcap, &blen, s[i]); i++; }
                    else { vcsv_buf_put(&buf, &bcap, &blen, s[i]); i++; }
                }
                if (i >= n) goto jfail_val;
                i++;
                VStr vf = vcsv_buf_take(&buf, &blen);
                vcsv_row_push_field(&cur, vf.s, vf.len);
            } else if ((s[i] >= '0' && s[i] <= '9') || s[i] == '-') {
                int64_t st = i;
                if (s[i] == '-') i++;
                int digits = 0;
                while (i < n && s[i] >= '0' && s[i] <= '9') { i++; digits = 1; }
                if (i < n && s[i] == '.') { i++; while (i < n && s[i] >= '0' && s[i] <= '9') { i++; digits = 1; } }
                if (i < n && (s[i] == 'e' || s[i] == 'E')) {
                    i++;
                    if (i < n && (s[i] == '+' || s[i] == '-')) i++;
                    int expd = 0;
                    while (i < n && s[i] >= '0' && s[i] <= '9') { i++; expd = 1; }
                    if (!expd) goto jfail_val;
                }
                if (!digits) goto jfail_val;
                int64_t vlen = i - st;
                char *vp = (char *)malloc((size_t)vlen + 1);
                if (!vp) { fprintf(stderr, "alloc error\n"); abort(); }
                memcpy(vp, s + st, (size_t)vlen);
                vp[vlen] = '\0';
                vcsv_row_push_field(&cur, vp, vlen);
            } else if (i + 4 <= n && memcmp(s + i, "true", 4) == 0) {
                char *vp = (char *)malloc(5);
                if (!vp) { fprintf(stderr, "alloc error\n"); abort(); }
                memcpy(vp, "true", 5);
                vcsv_row_push_field(&cur, vp, 4);
                i += 4;
            } else if (i + 5 <= n && memcmp(s + i, "false", 5) == 0) {
                char *vp = (char *)malloc(6);
                if (!vp) { fprintf(stderr, "alloc error\n"); abort(); }
                memcpy(vp, "false", 6);
                vcsv_row_push_field(&cur, vp, 5);
                i += 5;
            } else if (i + 4 <= n && memcmp(s + i, "null", 4) == 0) {
                char *vp = (char *)malloc(1);
                if (!vp) { fprintf(stderr, "alloc error\n"); abort(); }
                vp[0] = '\0';
                vcsv_row_push_field(&cur, vp, 0);
                i += 4;
            } else if (s[i] == '{' || s[i] == '[') {
                *emsg = vjson_err(i, "nested values need flat objects");
                goto jfail_free;
            } else goto jfail_val;
        }
        while (cur.nfields < keys.nfields) {
            char *zp = (char *)malloc(1);
            if (!zp) { fprintf(stderr, "alloc error\n"); abort(); }
            zp[0] = '\0';
            vcsv_row_push_field(&cur, zp, 0);
        }
        vcsv_table_push_row(t, cur);
        cur.fields = NULL; cur.nfields = cur.capfields = 0;
        in_obj = 0;
    }
    vjson_skip_ws(s, n, &i, &line);
    if (i < n) {
        *emsg = vjson_err(i, "trailing characters");
        goto jfail_free;
    }
    {
        VCsvRow hdr = {NULL, 0, 0};
        for (int64_t k = 0; k < keys.nfields; k++) {
            vcsv_row_push_field(&hdr, keys.fields[k].s, keys.fields[k].len);
        }
        free(keys.fields);
        VCsvTable combo = {NULL, 0, 0};
        vcsv_table_push_row(&combo, hdr);
        for (int64_t r = 0; r < t->nrows; r++) {
            vcsv_table_push_row(&combo, t->rows[r]);
        }
        free(t->rows);
        *t = combo;
    }
    free(buf);
    return 0;
jfail_comma:
    *emsg = vjson_err(i, "expected `,` between objects");
    goto jfail_free;
jfail_comma_in:
    *emsg = vjson_err(i, "expected `,` between members");
    goto jfail_free;
jfail_obj:
    *emsg = vjson_err(i, "expected object");
    goto jfail_free;
jfail_key:
    *emsg = vjson_err(i, "expected string key");
    goto jfail_free;
jfail_esc:
    *emsg = vjson_err(i, "bad string escape");
    goto jfail_free;
jfail_colon:
    *emsg = vjson_err(i, "expected `:`");
    goto jfail_free;
jfail_val:
    *emsg = vjson_err(i, "expected value");
    goto jfail_free;
jfail_free:
    if (in_obj) vcsv_free_row(&cur);
    vcsv_free_table(t);
    vcsv_free_row(&keys);
    free(buf);
    return i + 1;
}

typedef struct {
int64_t v_expected;
int64_t v_found;
} VShapeError;
typedef struct { VStr *data; int64_t len; int64_t cap; } VVec_String;
typedef struct { VVec_String *data; int64_t len; int64_t cap; } VVec_Vec_String;
typedef struct {
VVec_String v_header;
VVec_Vec_String v_rows;
} Vstd_csv__CsvTable;
typedef struct {
VVec_String v_names;
VVec_Vec_String v_cols;
int64_t v_nrows;
} Vstd_frame__DynamicFrame;
typedef struct {
int64_t v_matched;
int64_t v_left__only;
int64_t v_right__only;
int64_t v_left__rows;
int64_t v_right__rows;
int64_t v_out__rows;
} Vstd_frame__JoinAudit;
typedef struct {
Vstd_frame__DynamicFrame v_frame;
Vstd_frame__JoinAudit v_audit;
} Vstd_frame__JoinResult;
typedef struct {
VStr v_source;
int64_t v_hash;
VVec_String v_ops;
} Vstd_provenance__Provenance;
typedef struct {
Vstd_frame__DynamicFrame v_frame;
Vstd_provenance__Provenance v_prov;
} Vstd_provenance__TracedFrame;
typedef struct { int *data; int64_t len; int64_t cap; } VVec_Bool;
typedef struct { int64_t *data; int64_t len; int64_t cap; } VVec_Int64;
typedef struct {
VVec_Bool v_vis;
VVec_Int64 v_out;
} Vtrail_graph__BranchAcc;
typedef struct {
VVec_Bool v_vis;
VVec_String v_out;
} Vtrail_graph__LayoutAcc;
typedef struct {
int tag;
union {
struct {
VStr v___0;
} v0;
struct {
VStr v___0;
} v1;
struct { char _u; } v2;
struct {
VStr v___0;
VStr v___1;
} v3;
struct {
VStr v___0;
VStr v___1;
} v4;
struct {
VStr v___0;
VStr v___1;
} v5;
struct {
VStr v___0;
VStr v___1;
} v6;
struct {
VStr v___0;
} v7;
struct {
VStr v___0;
} v8;
struct {
VStr v___0;
} v9;
struct {
VStr v___0;
} v10;
struct {
VStr v___0;
int64_t v___1;
} v11;
struct {
VStr v___0;
int64_t v___1;
} v12;
struct { char _u; } v13;
struct {
VStr v___0;
} v14;
struct {
VStr v___0;
} v15;
} u;
} Vstd_frame__ColExpr;
typedef struct { double *data; int64_t len; int64_t cap; } VVec_Float64;
typedef struct {
int tag;
union {
struct {
VVec_String v___0;
} v0;
struct { char _u; } v1;
} u;
} VOption_Vec_String;
typedef struct {
int tag;
union {
struct {
int v___0;
} v0;
struct { char _u; } v1;
} u;
} VOption_Bool;
typedef struct {
int tag;
union {
struct {
double v___0;
} v0;
struct { char _u; } v1;
} u;
} VOption_Float64;
typedef struct {
int tag;
union {
struct {
int64_t v___0;
} v0;
struct { char _u; } v1;
} u;
} VOption_Int64;
typedef struct {
int tag;
union {
struct {
VStr v___0;
} v0;
struct { char _u; } v1;
} u;
} VOption_String;
typedef struct {
int tag;
union {
struct {
VVec_Vec_String v___0;
} v0;
struct {
VStr v___0;
} v1;
} u;
} VResult_Vec_Vec_String_String;
typedef struct {
int tag;
union {
struct {
Vstd_csv__CsvTable v___0;
} v0;
struct {
VStr v___0;
} v1;
} u;
} VResult_std_csv__CsvTable_String;
typedef struct {
int tag;
union {
struct {
Vstd_frame__JoinResult v___0;
} v0;
struct {
VStr v___0;
} v1;
} u;
} VResult_std_frame__JoinResult_String;
typedef struct {
int tag;
union {
struct {
Vstd_provenance__Provenance v___0;
} v0;
struct {
VStr v___0;
} v1;
} u;
} VResult_std_provenance__Provenance_String;
typedef struct {
int tag;
union {
struct {
VStr v___0;
} v0;
struct {
VStr v___0;
} v1;
} u;
} VResult_String_String;
typedef struct { VStr *keys; uint64_t *hashes; int64_t len; int64_t cap; int64_t *buckets; int64_t bucket_cap; } VStringIndex_;
static void v_drop_std_csv__CsvTable(Vstd_csv__CsvTable *v);
static Vstd_csv__CsvTable v_clone_std_csv__CsvTable(Vstd_csv__CsvTable v);
static void v_drop_std_frame__DynamicFrame(Vstd_frame__DynamicFrame *v);
static Vstd_frame__DynamicFrame v_clone_std_frame__DynamicFrame(Vstd_frame__DynamicFrame v);
static void v_drop_std_frame__JoinResult(Vstd_frame__JoinResult *v);
static Vstd_frame__JoinResult v_clone_std_frame__JoinResult(Vstd_frame__JoinResult v);
static void v_drop_std_provenance__Provenance(Vstd_provenance__Provenance *v);
static Vstd_provenance__Provenance v_clone_std_provenance__Provenance(Vstd_provenance__Provenance v);
static void v_drop_std_provenance__TracedFrame(Vstd_provenance__TracedFrame *v);
static Vstd_provenance__TracedFrame v_clone_std_provenance__TracedFrame(Vstd_provenance__TracedFrame v);
static void v_drop_trail_graph__BranchAcc(Vtrail_graph__BranchAcc *v);
static Vtrail_graph__BranchAcc v_clone_trail_graph__BranchAcc(Vtrail_graph__BranchAcc v);
static void v_drop_trail_graph__LayoutAcc(Vtrail_graph__LayoutAcc *v);
static Vtrail_graph__LayoutAcc v_clone_trail_graph__LayoutAcc(Vtrail_graph__LayoutAcc v);
static void v_drop_std_frame__ColExpr(Vstd_frame__ColExpr *v);
static Vstd_frame__ColExpr v_clone_std_frame__ColExpr(Vstd_frame__ColExpr v);
static void v_drop_Option_Vec_String(VOption_Vec_String *v);
static VOption_Vec_String v_clone_Option_Vec_String(VOption_Vec_String v);
static void v_drop_Option_String(VOption_String *v);
static VOption_String v_clone_Option_String(VOption_String v);
static void v_drop_Result_Vec_Vec_String_String(VResult_Vec_Vec_String_String *v);
static VResult_Vec_Vec_String_String v_clone_Result_Vec_Vec_String_String(VResult_Vec_Vec_String_String v);
static void v_drop_Result_std_csv__CsvTable_String(VResult_std_csv__CsvTable_String *v);
static VResult_std_csv__CsvTable_String v_clone_Result_std_csv__CsvTable_String(VResult_std_csv__CsvTable_String v);
static void v_drop_Result_std_frame__JoinResult_String(VResult_std_frame__JoinResult_String *v);
static VResult_std_frame__JoinResult_String v_clone_Result_std_frame__JoinResult_String(VResult_std_frame__JoinResult_String v);
static void v_drop_Result_std_provenance__Provenance_String(VResult_std_provenance__Provenance_String *v);
static VResult_std_provenance__Provenance_String v_clone_Result_std_provenance__Provenance_String(VResult_std_provenance__Provenance_String v);
static void v_drop_Result_String_String(VResult_String_String *v);
static VResult_String_String v_clone_Result_String_String(VResult_String_String v);
static void v_drop_StringIndex_(VStringIndex_ *v);
static VStringIndex_ v_clone_StringIndex_(VStringIndex_ v);
static void v_drop_Vec_Vec_String(VVec_Vec_String *v);
static VVec_Vec_String v_clone_Vec_Vec_String(VVec_Vec_String v);
static VVec_Vec_String vvec_Vec_Vec_String_new(void);
static void vvec_Vec_Vec_String_push(VVec_Vec_String *v, VVec_String x);
static VOption_Vec_String vvec_Vec_Vec_String_pop(VVec_Vec_String *v);
static VOption_Vec_String vvec_Vec_Vec_String_get(VVec_Vec_String *v, int64_t i);
static int64_t vvec_Vec_Vec_String_len(VVec_Vec_String *v);
static VVec_Vec_String vvec_Vec_Vec_String_with_capacity(int64_t n);
static int64_t vvec_Vec_Vec_String_capacity(VVec_Vec_String *v);
static void vvec_Vec_Vec_String_reserve(VVec_Vec_String *v, int64_t n);
static void vvec_Vec_Vec_String_resize(VVec_Vec_String *v, int64_t n, VVec_String x);
static void vvec_Vec_Vec_String_fill(VVec_Vec_String *v, VVec_String x);
static void vvec_Vec_Vec_String_copy_from(VVec_Vec_String *v, VVec_Vec_String *src);
static void v_drop_Vec_Bool(VVec_Bool *v);
static VVec_Bool v_clone_Vec_Bool(VVec_Bool v);
static VVec_Bool vvec_Vec_Bool_new(void);
static void vvec_Vec_Bool_push(VVec_Bool *v, int x);
static VOption_Bool vvec_Vec_Bool_pop(VVec_Bool *v);
static VOption_Bool vvec_Vec_Bool_get(VVec_Bool *v, int64_t i);
static int64_t vvec_Vec_Bool_len(VVec_Bool *v);
static VVec_Bool vvec_Vec_Bool_with_capacity(int64_t n);
static int64_t vvec_Vec_Bool_capacity(VVec_Bool *v);
static void vvec_Vec_Bool_reserve(VVec_Bool *v, int64_t n);
static void vvec_Vec_Bool_resize(VVec_Bool *v, int64_t n, int x);
static void vvec_Vec_Bool_fill(VVec_Bool *v, int x);
static void vvec_Vec_Bool_copy_from(VVec_Bool *v, VVec_Bool *src);
static void v_drop_Vec_Float64(VVec_Float64 *v);
static VVec_Float64 v_clone_Vec_Float64(VVec_Float64 v);
static VVec_Float64 vvec_Vec_Float64_new(void);
static void vvec_Vec_Float64_push(VVec_Float64 *v, double x);
static VOption_Float64 vvec_Vec_Float64_pop(VVec_Float64 *v);
static VOption_Float64 vvec_Vec_Float64_get(VVec_Float64 *v, int64_t i);
static int64_t vvec_Vec_Float64_len(VVec_Float64 *v);
static VVec_Float64 vvec_Vec_Float64_with_capacity(int64_t n);
static int64_t vvec_Vec_Float64_capacity(VVec_Float64 *v);
static void vvec_Vec_Float64_reserve(VVec_Float64 *v, int64_t n);
static void vvec_Vec_Float64_resize(VVec_Float64 *v, int64_t n, double x);
static void vvec_Vec_Float64_fill(VVec_Float64 *v, double x);
static void vvec_Vec_Float64_copy_from(VVec_Float64 *v, VVec_Float64 *src);
static VVec_Float64 vvec_Vec_Float64_add_scalar(VVec_Float64 *v, double s);
static VVec_Int64 vvec_Vec_Float64_cast_Vec_Int64(VVec_Float64 *v);
static void v_drop_Vec_Int64(VVec_Int64 *v);
static VVec_Int64 v_clone_Vec_Int64(VVec_Int64 v);
static VVec_Int64 vvec_Vec_Int64_new(void);
static void vvec_Vec_Int64_push(VVec_Int64 *v, int64_t x);
static VOption_Int64 vvec_Vec_Int64_pop(VVec_Int64 *v);
static VOption_Int64 vvec_Vec_Int64_get(VVec_Int64 *v, int64_t i);
static int64_t vvec_Vec_Int64_len(VVec_Int64 *v);
static VVec_Int64 vvec_Vec_Int64_with_capacity(int64_t n);
static int64_t vvec_Vec_Int64_capacity(VVec_Int64 *v);
static void vvec_Vec_Int64_reserve(VVec_Int64 *v, int64_t n);
static void vvec_Vec_Int64_resize(VVec_Int64 *v, int64_t n, int64_t x);
static void vvec_Vec_Int64_fill(VVec_Int64 *v, int64_t x);
static void vvec_Vec_Int64_copy_from(VVec_Int64 *v, VVec_Int64 *src);
static VVec_Int64 vvec_Vec_Int64_add_scalar(VVec_Int64 *v, int64_t s);
static VVec_Float64 vvec_Vec_Int64_cast_Vec_Float64(VVec_Int64 *v);
static void v_drop_Vec_String(VVec_String *v);
static VVec_String v_clone_Vec_String(VVec_String v);
static VVec_String vvec_Vec_String_new(void);
static void vvec_Vec_String_push(VVec_String *v, VStr x);
static VOption_String vvec_Vec_String_pop(VVec_String *v);
static VOption_String vvec_Vec_String_get(VVec_String *v, int64_t i);
static int64_t vvec_Vec_String_len(VVec_String *v);
static VVec_String vvec_Vec_String_with_capacity(int64_t n);
static int64_t vvec_Vec_String_capacity(VVec_String *v);
static void vvec_Vec_String_reserve(VVec_String *v, int64_t n);
static void vvec_Vec_String_resize(VVec_String *v, int64_t n, VStr x);
static void vvec_Vec_String_fill(VVec_String *v, VStr x);
static void vvec_Vec_String_copy_from(VVec_String *v, VVec_String *src);
static void v_drop_std_csv__CsvTable(Vstd_csv__CsvTable *v) {
v_drop_Vec_String(&v->v_header);
v_drop_Vec_Vec_String(&v->v_rows);
}
static Vstd_csv__CsvTable v_clone_std_csv__CsvTable(Vstd_csv__CsvTable v) {
Vstd_csv__CsvTable c;
c.v_header = v_clone_Vec_String(v.v_header);
c.v_rows = v_clone_Vec_Vec_String(v.v_rows);
return c;
}
static void v_drop_std_frame__DynamicFrame(Vstd_frame__DynamicFrame *v) {
v_drop_Vec_String(&v->v_names);
v_drop_Vec_Vec_String(&v->v_cols);
}
static Vstd_frame__DynamicFrame v_clone_std_frame__DynamicFrame(Vstd_frame__DynamicFrame v) {
Vstd_frame__DynamicFrame c;
c.v_names = v_clone_Vec_String(v.v_names);
c.v_cols = v_clone_Vec_Vec_String(v.v_cols);
c.v_nrows = v.v_nrows;
return c;
}
static void v_drop_std_frame__JoinResult(Vstd_frame__JoinResult *v) {
v_drop_std_frame__DynamicFrame(&v->v_frame);
}
static Vstd_frame__JoinResult v_clone_std_frame__JoinResult(Vstd_frame__JoinResult v) {
Vstd_frame__JoinResult c;
c.v_frame = v_clone_std_frame__DynamicFrame(v.v_frame);
c.v_audit = v.v_audit;
return c;
}
static void v_drop_std_provenance__Provenance(Vstd_provenance__Provenance *v) {
vstr_free(&v->v_source);
v_drop_Vec_String(&v->v_ops);
}
static Vstd_provenance__Provenance v_clone_std_provenance__Provenance(Vstd_provenance__Provenance v) {
Vstd_provenance__Provenance c;
c.v_source = vstr_clone(v.v_source);
c.v_hash = v.v_hash;
c.v_ops = v_clone_Vec_String(v.v_ops);
return c;
}
static void v_drop_std_provenance__TracedFrame(Vstd_provenance__TracedFrame *v) {
v_drop_std_frame__DynamicFrame(&v->v_frame);
v_drop_std_provenance__Provenance(&v->v_prov);
}
static Vstd_provenance__TracedFrame v_clone_std_provenance__TracedFrame(Vstd_provenance__TracedFrame v) {
Vstd_provenance__TracedFrame c;
c.v_frame = v_clone_std_frame__DynamicFrame(v.v_frame);
c.v_prov = v_clone_std_provenance__Provenance(v.v_prov);
return c;
}
static void v_drop_trail_graph__BranchAcc(Vtrail_graph__BranchAcc *v) {
v_drop_Vec_Bool(&v->v_vis);
v_drop_Vec_Int64(&v->v_out);
}
static Vtrail_graph__BranchAcc v_clone_trail_graph__BranchAcc(Vtrail_graph__BranchAcc v) {
Vtrail_graph__BranchAcc c;
c.v_vis = v_clone_Vec_Bool(v.v_vis);
c.v_out = v_clone_Vec_Int64(v.v_out);
return c;
}
static void v_drop_trail_graph__LayoutAcc(Vtrail_graph__LayoutAcc *v) {
v_drop_Vec_Bool(&v->v_vis);
v_drop_Vec_String(&v->v_out);
}
static Vtrail_graph__LayoutAcc v_clone_trail_graph__LayoutAcc(Vtrail_graph__LayoutAcc v) {
Vtrail_graph__LayoutAcc c;
c.v_vis = v_clone_Vec_Bool(v.v_vis);
c.v_out = v_clone_Vec_String(v.v_out);
return c;
}
static void v_drop_std_frame__ColExpr(Vstd_frame__ColExpr *v) {
switch (v->tag) {
case 0: vstr_free(&v->u.v0.v___0);break;
case 1: vstr_free(&v->u.v1.v___0);break;
case 3: vstr_free(&v->u.v3.v___0);vstr_free(&v->u.v3.v___1);break;
case 4: vstr_free(&v->u.v4.v___0);vstr_free(&v->u.v4.v___1);break;
case 5: vstr_free(&v->u.v5.v___0);vstr_free(&v->u.v5.v___1);break;
case 6: vstr_free(&v->u.v6.v___0);vstr_free(&v->u.v6.v___1);break;
case 7: vstr_free(&v->u.v7.v___0);break;
case 8: vstr_free(&v->u.v8.v___0);break;
case 9: vstr_free(&v->u.v9.v___0);break;
case 10: vstr_free(&v->u.v10.v___0);break;
case 11: vstr_free(&v->u.v11.v___0);break;
case 12: vstr_free(&v->u.v12.v___0);break;
case 14: vstr_free(&v->u.v14.v___0);break;
case 15: vstr_free(&v->u.v15.v___0);break;
default: break;
}
}
static Vstd_frame__ColExpr v_clone_std_frame__ColExpr(Vstd_frame__ColExpr v) {
Vstd_frame__ColExpr c;
c.tag = v.tag;
switch (v.tag) {
case 0: c.u.v0.v___0 = vstr_clone(v.u.v0.v___0);break;
case 1: c.u.v1.v___0 = vstr_clone(v.u.v1.v___0);break;
case 3: c.u.v3.v___0 = vstr_clone(v.u.v3.v___0);c.u.v3.v___1 = vstr_clone(v.u.v3.v___1);break;
case 4: c.u.v4.v___0 = vstr_clone(v.u.v4.v___0);c.u.v4.v___1 = vstr_clone(v.u.v4.v___1);break;
case 5: c.u.v5.v___0 = vstr_clone(v.u.v5.v___0);c.u.v5.v___1 = vstr_clone(v.u.v5.v___1);break;
case 6: c.u.v6.v___0 = vstr_clone(v.u.v6.v___0);c.u.v6.v___1 = vstr_clone(v.u.v6.v___1);break;
case 7: c.u.v7.v___0 = vstr_clone(v.u.v7.v___0);break;
case 8: c.u.v8.v___0 = vstr_clone(v.u.v8.v___0);break;
case 9: c.u.v9.v___0 = vstr_clone(v.u.v9.v___0);break;
case 10: c.u.v10.v___0 = vstr_clone(v.u.v10.v___0);break;
case 11: c.u.v11.v___0 = vstr_clone(v.u.v11.v___0);c.u.v11.v___1 = v.u.v11.v___1;break;
case 12: c.u.v12.v___0 = vstr_clone(v.u.v12.v___0);c.u.v12.v___1 = v.u.v12.v___1;break;
case 14: c.u.v14.v___0 = vstr_clone(v.u.v14.v___0);break;
case 15: c.u.v15.v___0 = vstr_clone(v.u.v15.v___0);break;
default: break;
}
return c;
}
static void v_drop_Option_Vec_String(VOption_Vec_String *v) {
switch (v->tag) {
case 0: v_drop_Vec_String(&v->u.v0.v___0);break;
default: break;
}
}
static VOption_Vec_String v_clone_Option_Vec_String(VOption_Vec_String v) {
VOption_Vec_String c;
c.tag = v.tag;
switch (v.tag) {
case 0: c.u.v0.v___0 = v_clone_Vec_String(v.u.v0.v___0);break;
default: break;
}
return c;
}
static void v_drop_Option_String(VOption_String *v) {
switch (v->tag) {
case 0: vstr_free(&v->u.v0.v___0);break;
default: break;
}
}
static VOption_String v_clone_Option_String(VOption_String v) {
VOption_String c;
c.tag = v.tag;
switch (v.tag) {
case 0: c.u.v0.v___0 = vstr_clone(v.u.v0.v___0);break;
default: break;
}
return c;
}
static void v_drop_Result_Vec_Vec_String_String(VResult_Vec_Vec_String_String *v) {
switch (v->tag) {
case 0: v_drop_Vec_Vec_String(&v->u.v0.v___0);break;
case 1: vstr_free(&v->u.v1.v___0);break;
default: break;
}
}
static VResult_Vec_Vec_String_String v_clone_Result_Vec_Vec_String_String(VResult_Vec_Vec_String_String v) {
VResult_Vec_Vec_String_String c;
c.tag = v.tag;
switch (v.tag) {
case 0: c.u.v0.v___0 = v_clone_Vec_Vec_String(v.u.v0.v___0);break;
case 1: c.u.v1.v___0 = vstr_clone(v.u.v1.v___0);break;
default: break;
}
return c;
}
static void v_drop_Result_std_csv__CsvTable_String(VResult_std_csv__CsvTable_String *v) {
switch (v->tag) {
case 0: v_drop_std_csv__CsvTable(&v->u.v0.v___0);break;
case 1: vstr_free(&v->u.v1.v___0);break;
default: break;
}
}
static VResult_std_csv__CsvTable_String v_clone_Result_std_csv__CsvTable_String(VResult_std_csv__CsvTable_String v) {
VResult_std_csv__CsvTable_String c;
c.tag = v.tag;
switch (v.tag) {
case 0: c.u.v0.v___0 = v_clone_std_csv__CsvTable(v.u.v0.v___0);break;
case 1: c.u.v1.v___0 = vstr_clone(v.u.v1.v___0);break;
default: break;
}
return c;
}
static void v_drop_Result_std_frame__JoinResult_String(VResult_std_frame__JoinResult_String *v) {
switch (v->tag) {
case 0: v_drop_std_frame__JoinResult(&v->u.v0.v___0);break;
case 1: vstr_free(&v->u.v1.v___0);break;
default: break;
}
}
static VResult_std_frame__JoinResult_String v_clone_Result_std_frame__JoinResult_String(VResult_std_frame__JoinResult_String v) {
VResult_std_frame__JoinResult_String c;
c.tag = v.tag;
switch (v.tag) {
case 0: c.u.v0.v___0 = v_clone_std_frame__JoinResult(v.u.v0.v___0);break;
case 1: c.u.v1.v___0 = vstr_clone(v.u.v1.v___0);break;
default: break;
}
return c;
}
static void v_drop_Result_std_provenance__Provenance_String(VResult_std_provenance__Provenance_String *v) {
switch (v->tag) {
case 0: v_drop_std_provenance__Provenance(&v->u.v0.v___0);break;
case 1: vstr_free(&v->u.v1.v___0);break;
default: break;
}
}
static VResult_std_provenance__Provenance_String v_clone_Result_std_provenance__Provenance_String(VResult_std_provenance__Provenance_String v) {
VResult_std_provenance__Provenance_String c;
c.tag = v.tag;
switch (v.tag) {
case 0: c.u.v0.v___0 = v_clone_std_provenance__Provenance(v.u.v0.v___0);break;
case 1: c.u.v1.v___0 = vstr_clone(v.u.v1.v___0);break;
default: break;
}
return c;
}
static void v_drop_Result_String_String(VResult_String_String *v) {
switch (v->tag) {
case 0: vstr_free(&v->u.v0.v___0);break;
case 1: vstr_free(&v->u.v1.v___0);break;
default: break;
}
}
static VResult_String_String v_clone_Result_String_String(VResult_String_String v) {
VResult_String_String c;
c.tag = v.tag;
switch (v.tag) {
case 0: c.u.v0.v___0 = vstr_clone(v.u.v0.v___0);break;
case 1: c.u.v1.v___0 = vstr_clone(v.u.v1.v___0);break;
default: break;
}
return c;
}

static VStringIndex_ vsi_new(void) {
    VStringIndex_ v = {NULL, NULL, 0, 0, NULL, 0};
    return v;
}
static void vsi_rehash(VStringIndex_ *v, int64_t ncap) {
    if (ncap < 8) ncap = 8;
    uint64_t cap = (uint64_t)ncap;
    cap--;
    cap |= cap >> 1;
    cap |= cap >> 2;
    cap |= cap >> 4;
    cap |= cap >> 8;
    cap |= cap >> 16;
    cap |= cap >> 32;
    cap++;
    if (cap == 0 || cap > (uint64_t)INT64_MAX) {
        fprintf(stderr, "allocation size overflow\n");
        abort();
    }
    while (cap <= (uint64_t)v->len) {
        if (cap > (uint64_t)INT64_MAX / 2) {
            fprintf(stderr, "allocation size overflow\n");
            abort();
        }
        cap *= 2;
    }
    if (cap > (uint64_t)SIZE_MAX / sizeof(int64_t)) {
        fprintf(stderr, "allocation size overflow\n");
        abort();
    }
    int64_t *nb = (int64_t *)calloc((size_t)cap, sizeof(int64_t));
    if (!nb) { fprintf(stderr, "alloc error\n"); abort(); }
    int64_t mask = (int64_t)(cap - 1);
    for (int64_t i = 0; i < v->len; i++) {
        int64_t at = (int64_t)((uint64_t)v->hashes[i] & (uint64_t)mask);
        while (nb[at] != 0) { at = (at + 1) & mask; }
        nb[at] = i + 1;
    }
    free(v->buckets);
    v->buckets = nb;
    v->bucket_cap = (int64_t)cap;
}
static void vsi_reserve(VStringIndex_ *v, int64_t need) {
    if (need < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
    if (need <= v->cap) return;
    if ((uint64_t)need > (uint64_t)SIZE_MAX / sizeof(VStr) ||
        (uint64_t)need > (uint64_t)SIZE_MAX / sizeof(uint64_t)) {
        fprintf(stderr, "allocation size overflow\n");
        abort();
    }
    int64_t target = v->cap ? v->cap : 4;
    while (target < need) {
        if (target > INT64_MAX / 2) {
            fprintf(stderr, "allocation size overflow\n");
            abort();
        }
        target *= 2;
    }
    VStr *nk = (VStr *)realloc(v->keys, (size_t)target * sizeof(VStr));
    if (!nk) { fprintf(stderr, "alloc error\n"); abort(); }
    v->keys = nk;
    uint64_t *nh = (uint64_t *)realloc(v->hashes, (size_t)target * sizeof(uint64_t));
    if (!nh) { fprintf(stderr, "alloc error\n"); abort(); }
    v->hashes = nh;
    v->cap = target;
}
static int64_t vsi_find_hashed(VStringIndex_ *v, VStr key, uint64_t h) {
    if (v->bucket_cap == 0) return -1;
    int64_t mask = v->bucket_cap - 1;
    int64_t at = (int64_t)(h & (uint64_t)mask);
    for (int64_t e = v->bucket_cap; e > 0; e--) {
        int64_t slot = v->buckets[at];
        if (slot == 0) return -1;
        int64_t i = slot - 1;
        if (v->hashes[i] == h && vstr_eq(v->keys[i], key)) return i;
        at = (at + 1) & mask;
    }
    return -1;
}
static int64_t vsi_len(VStringIndex_ *v) { return v->len; }
static int vsi_contains(VStringIndex_ *v, VStr key) {
    return vsi_find_hashed(v, key, (uint64_t)v_hash_str(key)) >= 0;
}
static VOption_Int64 vsi_get(VStringIndex_ *v, VStr key) {
    int64_t at = vsi_find_hashed(v, key, (uint64_t)v_hash_str(key));
    if (at < 0) return (VOption_Int64){ .tag = 1 };
    return (VOption_Int64){ .tag = 0, .u = { .v0 = { .v___0 = at } } };
}
static int64_t vsi_get_or_insert(VStringIndex_ *v, VStr key) {
    uint64_t h = (uint64_t)v_hash_str(key);
    int64_t found = vsi_find_hashed(v, key, h);
    if (found >= 0) return found;
    if (v->len == INT64_MAX) {
        fprintf(stderr, "allocation size overflow\n");
        abort();
    }
    if (v->bucket_cap == 0 || (uint64_t)(v->len + 1) > (uint64_t)v->bucket_cap / 2) {
        if (v->bucket_cap == 0) {
            vsi_rehash(v, 8);
        } else {
            if (v->bucket_cap > INT64_MAX / 2) {
                fprintf(stderr, "allocation size overflow\n");
                abort();
            }
            vsi_rehash(v, v->bucket_cap * 2);
        }
    }
    vsi_reserve(v, v->len + 1);
    v->keys[v->len] = vstr_clone(key);
    v->hashes[v->len] = h;
    v->len += 1;
    int64_t mask = v->bucket_cap - 1;
    int64_t at = (int64_t)(h & (uint64_t)mask);
    while (v->buckets[at] != 0) { at = (at + 1) & mask; }
    v->buckets[at] = v->len;
    return v->len - 1;
}
static VVec_String vsi_keys(VStringIndex_ *v) {
    VVec_String out = vvec_Vec_String_with_capacity(v->len);
    for (int64_t i = 0; i < v->len; i++) {
        vvec_Vec_String_push(&out, vstr_clone(v->keys[i]));
    }
    return out;
}
static void v_drop_StringIndex_(VStringIndex_ *v) {
    if (v->keys) {
        for (int64_t i = 0; i < v->len; i++) vstr_free(&v->keys[i]);
        free(v->keys);
        v->keys = NULL;
    }
    free(v->hashes);
    v->hashes = NULL;
    free(v->buckets);
    v->buckets = NULL;
    v->len = 0;
    v->cap = 0;
    v->bucket_cap = 0;
}
static VStringIndex_ v_clone_StringIndex_(VStringIndex_ v) {
    if (v.len == 0) return vsi_new();
    if (v.len > INT64_MAX / 2) {
        fprintf(stderr, "allocation size overflow\n");
        abort();
    }
    int64_t bcap = 8;
    while (bcap < v.len * 2) {
        if (bcap > INT64_MAX / 2) {
            fprintf(stderr, "allocation size overflow\n");
            abort();
        }
        bcap *= 2;
    }
    VStringIndex_ out = vsi_new();
    vsi_reserve(&out, v.len);
    for (int64_t i = 0; i < v.len; i++) {
        out.keys[i] = vstr_clone(v.keys[i]);
        out.hashes[i] = v.hashes[i];
    }
    out.len = v.len;
    vsi_rehash(&out, bcap);
    return out;
}
static VVec_Vec_String vvec_Vec_Vec_String_new(void) { VVec_Vec_String v = {NULL, 0, 0}; return v; }
static VVec_Vec_String vvec_Vec_Vec_String_with_capacity(int64_t n) {
VVec_Vec_String v = {NULL, 0, 0};
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n == 0) return v;
if ((uint64_t)n > (uint64_t)SIZE_MAX / sizeof(VVec_String)) { fprintf(stderr, "allocation size overflow\n"); abort(); }
v.data = (VVec_String *)valloc_or_abort((size_t)n * sizeof(VVec_String));
v.cap = n;
return v;
}
static int64_t vvec_Vec_Vec_String_capacity(VVec_Vec_String *v) { return v->cap; }
static void vvec_Vec_Vec_String_reserve(VVec_Vec_String *v, int64_t n) {
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n <= v->cap - v->len) return;
int64_t need = v->len + n;
if (need < v->len) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (v->cap > INT64_MAX / 2) { fprintf(stderr, "allocation size overflow\n"); abort(); }
int64_t target = v->cap ? v->cap * 2 : 4;
if (target < need) target = need;
if ((uint64_t)target > (uint64_t)SIZE_MAX / sizeof(VVec_String)) { fprintf(stderr, "allocation size overflow\n"); abort(); }
VVec_String *nd = (VVec_String *)realloc(v->data, (size_t)target * sizeof(VVec_String));
if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
v->data = nd; v->cap = target;
}
static void vvec_Vec_Vec_String_resize(VVec_Vec_String *v, int64_t n, VVec_String x) {
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n < v->len) {
for (int64_t i = n; i < v->len; ++i) { v_drop_Vec_String(&v->data[i]); }
v->len = n;
return;
}
if (n > v->len) {
vvec_Vec_Vec_String_reserve(v, n - v->len);
for (int64_t i = v->len; i < n; ++i) v->data[i] = x;
v->len = n;
}
}
static void vvec_Vec_Vec_String_fill(VVec_Vec_String *v, VVec_String x) {
for (int64_t i = 0; i < v->len; ++i) v->data[i] = x;
}
static void vvec_Vec_Vec_String_copy_from(VVec_Vec_String *v, VVec_Vec_String *src) {
if (v == src) return;
if (v->len < src->len) { fprintf(stderr, "index out of bounds\n"); abort(); }
for (int64_t i = 0; i < src->len; ++i) {
v_drop_Vec_String(&v->data[i]); v->data[i] = v_clone_Vec_String(src->data[i]);
}
}
static void vvec_Vec_Vec_String_push(VVec_Vec_String *v, VVec_String x) {
if (v->len == v->cap) {
int64_t ncap = v->cap ? v->cap * 2 : 4;
VVec_String *nd = (VVec_String *)realloc(v->data, (size_t)ncap * sizeof(VVec_String));
if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
v->data = nd; v->cap = ncap;
}
v->data[v->len++] = x;
}
static VOption_Vec_String vvec_Vec_Vec_String_pop(VVec_Vec_String *v) {
if (v->len == 0) { return (VOption_Vec_String){ .tag = 1 }; }
--v->len;
return (VOption_Vec_String){ .tag = 0, .u = { .v0 = { .v___0 = v->data[v->len] } } };
}
static VOption_Vec_String vvec_Vec_Vec_String_get(VVec_Vec_String *v, int64_t i) {
if (i < 0 || i >= v->len) { return (VOption_Vec_String){ .tag = 1 }; }
return (VOption_Vec_String){ .tag = 0, .u = { .v0 = { .v___0 = v_clone_Vec_String(v->data[i]) } } };
}
static int64_t vvec_Vec_Vec_String_len(VVec_Vec_String *v) { return v->len; }
static void vvec_Vec_Vec_String_shuffle(VVec_Vec_String *v, VRng *r) {if (v->len < 2) return;char tmp[64];for (int64_t i = v->len - 1; i > 0; --i) {int64_t j = (int64_t)(vrng_next(r) % (uint64_t)(i + 1));if ((uint64_t)sizeof(VVec_String) <= sizeof(tmp)) {memcpy(tmp, &v->data[i], sizeof(VVec_String));memcpy(&v->data[i], &v->data[j], sizeof(VVec_String));memcpy(&v->data[j], tmp, sizeof(VVec_String));} else {char *big = (char *)malloc(sizeof(VVec_String));if (!big) { fprintf(stderr, "alloc error\n"); abort(); }memcpy(big, &v->data[i], sizeof(VVec_String));memcpy(&v->data[i], &v->data[j], sizeof(VVec_String));memcpy(&v->data[j], big, sizeof(VVec_String));free(big);}}}
static VVec_Vec_String vvec_Vec_Vec_String_sample(VVec_Vec_String *v, int64_t n, VRng *r) {VVec_Vec_String out = vvec_Vec_Vec_String_new();if (v->len == 0 || n <= 0) return out;if (n > v->len) n = v->len;int64_t *idx = (int64_t *)malloc((size_t)v->len * sizeof(int64_t));if (!idx) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t i = 0; i < v->len; ++i) idx[i] = i;for (int64_t i = 0; i < n; ++i) {int64_t j = i + (int64_t)(vrng_next(r) % (uint64_t)(v->len - i));int64_t t2 = idx[i]; idx[i] = idx[j]; idx[j] = t2;}for (int64_t i = 0; i < n; ++i) vvec_Vec_Vec_String_push(&out, v_clone_Vec_String(v->data[idx[i]]));free(idx);return out;}
static VVec_Vec_String vvec_Vec_Vec_String_slice(VVec_Vec_String *v, int64_t a, int64_t b) {VVec_Vec_String o = vvec_Vec_Vec_String_new();if (a < 0 || b < a || b > v->len) { fprintf(stderr, "index out of bounds\n"); abort(); }for (int64_t i = a; i < b; ++i) { vvec_Vec_Vec_String_push(&o, v_clone_Vec_String(v->data[i])); }return o;}
static void vvec_Vec_Vec_String_reverse(VVec_Vec_String *v) {for (int64_t i = 0, j = v->len - 1; i < j; ++i, --j) {VVec_String tmp = v->data[i]; v->data[i] = v->data[j]; v->data[j] = tmp;}}
static void v_drop_Vec_Vec_String(VVec_Vec_String *v) {
if (v->data) {
for (int64_t i = 0; i < v->len; ++i) { v_drop_Vec_String(&v->data[i]); }
free(v->data); v->data = NULL; v->len = 0; v->cap = 0;
}
}
static VVec_Vec_String v_clone_Vec_Vec_String(VVec_Vec_String v) {
VVec_Vec_String c = {NULL, 0, 0};
if (v.len > 0) {
c.data = (VVec_String *)malloc((size_t)v.len * sizeof(VVec_String));
if (!c.data) { fprintf(stderr, "alloc error\n"); abort(); }
c.len = v.len; c.cap = v.len;
for (int64_t i = 0; i < v.len; ++i) {
c.data[i] = v_clone_Vec_String(v.data[i]);
}
}
return c;
}
static VVec_Bool vvec_Vec_Bool_new(void) { VVec_Bool v = {NULL, 0, 0}; return v; }
static VVec_Bool vvec_Vec_Bool_with_capacity(int64_t n) {
VVec_Bool v = {NULL, 0, 0};
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n == 0) return v;
if ((uint64_t)n > (uint64_t)SIZE_MAX / sizeof(int)) { fprintf(stderr, "allocation size overflow\n"); abort(); }
v.data = (int *)valloc_or_abort((size_t)n * sizeof(int));
v.cap = n;
return v;
}
static int64_t vvec_Vec_Bool_capacity(VVec_Bool *v) { return v->cap; }
static void vvec_Vec_Bool_reserve(VVec_Bool *v, int64_t n) {
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n <= v->cap - v->len) return;
int64_t need = v->len + n;
if (need < v->len) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (v->cap > INT64_MAX / 2) { fprintf(stderr, "allocation size overflow\n"); abort(); }
int64_t target = v->cap ? v->cap * 2 : 4;
if (target < need) target = need;
if ((uint64_t)target > (uint64_t)SIZE_MAX / sizeof(int)) { fprintf(stderr, "allocation size overflow\n"); abort(); }
int *nd = (int *)realloc(v->data, (size_t)target * sizeof(int));
if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
v->data = nd; v->cap = target;
}
static void vvec_Vec_Bool_resize(VVec_Bool *v, int64_t n, int x) {
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n < v->len) {

v->len = n;
return;
}
if (n > v->len) {
vvec_Vec_Bool_reserve(v, n - v->len);
for (int64_t i = v->len; i < n; ++i) v->data[i] = x;
v->len = n;
}
}
static void vvec_Vec_Bool_fill(VVec_Bool *v, int x) {
for (int64_t i = 0; i < v->len; ++i) v->data[i] = x;
}
static void vvec_Vec_Bool_copy_from(VVec_Bool *v, VVec_Bool *src) {
if (v == src) return;
if (v->len < src->len) { fprintf(stderr, "index out of bounds\n"); abort(); }
for (int64_t i = 0; i < src->len; ++i) {
v->data[i] = src->data[i];
}
}
static void vvec_Vec_Bool_push(VVec_Bool *v, int x) {
if (v->len == v->cap) {
int64_t ncap = v->cap ? v->cap * 2 : 4;
int *nd = (int *)realloc(v->data, (size_t)ncap * sizeof(int));
if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
v->data = nd; v->cap = ncap;
}
v->data[v->len++] = x;
}
static VOption_Bool vvec_Vec_Bool_pop(VVec_Bool *v) {
if (v->len == 0) { return (VOption_Bool){ .tag = 1 }; }
--v->len;
return (VOption_Bool){ .tag = 0, .u = { .v0 = { .v___0 = v->data[v->len] } } };
}
static VOption_Bool vvec_Vec_Bool_get(VVec_Bool *v, int64_t i) {
if (i < 0 || i >= v->len) { return (VOption_Bool){ .tag = 1 }; }
return (VOption_Bool){ .tag = 0, .u = { .v0 = { .v___0 = v->data[i] } } };
}
static int64_t vvec_Vec_Bool_len(VVec_Bool *v) { return v->len; }
static void vvec_Vec_Bool_shuffle(VVec_Bool *v, VRng *r) {if (v->len < 2) return;char tmp[64];for (int64_t i = v->len - 1; i > 0; --i) {int64_t j = (int64_t)(vrng_next(r) % (uint64_t)(i + 1));if ((uint64_t)sizeof(int) <= sizeof(tmp)) {memcpy(tmp, &v->data[i], sizeof(int));memcpy(&v->data[i], &v->data[j], sizeof(int));memcpy(&v->data[j], tmp, sizeof(int));} else {char *big = (char *)malloc(sizeof(int));if (!big) { fprintf(stderr, "alloc error\n"); abort(); }memcpy(big, &v->data[i], sizeof(int));memcpy(&v->data[i], &v->data[j], sizeof(int));memcpy(&v->data[j], big, sizeof(int));free(big);}}}
static VVec_Bool vvec_Vec_Bool_sample(VVec_Bool *v, int64_t n, VRng *r) {VVec_Bool out = vvec_Vec_Bool_new();if (v->len == 0 || n <= 0) return out;if (n > v->len) n = v->len;int64_t *idx = (int64_t *)malloc((size_t)v->len * sizeof(int64_t));if (!idx) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t i = 0; i < v->len; ++i) idx[i] = i;for (int64_t i = 0; i < n; ++i) {int64_t j = i + (int64_t)(vrng_next(r) % (uint64_t)(v->len - i));int64_t t2 = idx[i]; idx[i] = idx[j]; idx[j] = t2;}for (int64_t i = 0; i < n; ++i) vvec_Vec_Bool_push(&out, v->data[idx[i]]);free(idx);return out;}
static void vvec_Vec_Bool_sort(VVec_Bool *v) {if (v->len < 2) return;int *tmp = (int *)malloc((size_t)v->len * sizeof(int));if (!tmp) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t w = 1; w < v->len; w *= 2) {for (int64_t lo = 0; lo < v->len; lo += 2 * w) { int64_t mid = lo + w < v->len ? lo + w : v->len; int64_t hi = lo + 2 * w < v->len ? lo + 2 * w : v->len; int64_t i = lo, j = mid, k = lo;while (i < mid && j < hi) { if (((v->data[j]) < (v->data[i]) ? -1 : ((v->data[j]) > (v->data[i]) ? 1 : 0)) < 0) { tmp[k++] = v->data[j]; j++; } else { tmp[k++] = v->data[i]; i++; } } while (i < mid) { tmp[k++] = v->data[i]; i++; } while (j < hi) { tmp[k++] = v->data[j]; j++; } for (k = lo; k < hi; ++k) { v->data[k] = tmp[k]; } }}free(tmp);}
static VVec_Int64 vvec_Vec_Bool_order(VVec_Bool *v) {VVec_Int64 idx = vvec_Vec_Int64_new();for (int64_t i = 0; i < v->len; ++i) { vvec_Vec_Int64_push(&idx, i); }if (v->len < 2) return idx;int64_t *tmp = (int64_t *)malloc((size_t)v->len * sizeof(int64_t));if (!tmp) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t w = 1; w < v->len; w *= 2) {for (int64_t lo = 0; lo < v->len; lo += 2 * w) { int64_t mid = lo + w < v->len ? lo + w : v->len; int64_t hi = lo + 2 * w < v->len ? lo + 2 * w : v->len; int64_t i = lo, j = mid, k = lo;while (i < mid && j < hi) { if (((v->data[idx.data[j]]) < (v->data[idx.data[i]]) ? -1 : ((v->data[idx.data[j]]) > (v->data[idx.data[i]]) ? 1 : 0)) < 0) { tmp[k++] = idx.data[j]; j++; } else { tmp[k++] = idx.data[i]; i++; } } while (i < mid) { tmp[k++] = idx.data[i]; i++; } while (j < hi) { tmp[k++] = idx.data[j]; j++; } for (k = lo; k < hi; ++k) { idx.data[k] = tmp[k]; } }}free(tmp);return idx;}
static VVec_Bool vvec_Vec_Bool_slice(VVec_Bool *v, int64_t a, int64_t b) {VVec_Bool o = vvec_Vec_Bool_new();if (a < 0 || b < a || b > v->len) { fprintf(stderr, "index out of bounds\n"); abort(); }for (int64_t i = a; i < b; ++i) { vvec_Vec_Bool_push(&o, v->data[i]); }return o;}
static void vvec_Vec_Bool_reverse(VVec_Bool *v) {for (int64_t i = 0, j = v->len - 1; i < j; ++i, --j) {int tmp = v->data[i]; v->data[i] = v->data[j]; v->data[j] = tmp;}}
static void v_drop_Vec_Bool(VVec_Bool *v) {
if (v->data) {
free(v->data); v->data = NULL; v->len = 0; v->cap = 0;
}
}
static VVec_Bool v_clone_Vec_Bool(VVec_Bool v) {
VVec_Bool c = {NULL, 0, 0};
if (v.len > 0) {
c.data = (int *)malloc((size_t)v.len * sizeof(int));
if (!c.data) { fprintf(stderr, "alloc error\n"); abort(); }
c.len = v.len; c.cap = v.len;
for (int64_t i = 0; i < v.len; ++i) {
c.data[i] = v.data[i];
}
}
return c;
}
static VVec_Float64 vvec_Vec_Float64_new(void) { VVec_Float64 v = {NULL, 0, 0}; return v; }
static VVec_Float64 vvec_Vec_Float64_with_capacity(int64_t n) {
VVec_Float64 v = {NULL, 0, 0};
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n == 0) return v;
if ((uint64_t)n > (uint64_t)SIZE_MAX / sizeof(double)) { fprintf(stderr, "allocation size overflow\n"); abort(); }
v.data = (double *)valloc_or_abort((size_t)n * sizeof(double));
v.cap = n;
return v;
}
static int64_t vvec_Vec_Float64_capacity(VVec_Float64 *v) { return v->cap; }
static void vvec_Vec_Float64_reserve(VVec_Float64 *v, int64_t n) {
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n <= v->cap - v->len) return;
int64_t need = v->len + n;
if (need < v->len) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (v->cap > INT64_MAX / 2) { fprintf(stderr, "allocation size overflow\n"); abort(); }
int64_t target = v->cap ? v->cap * 2 : 4;
if (target < need) target = need;
if ((uint64_t)target > (uint64_t)SIZE_MAX / sizeof(double)) { fprintf(stderr, "allocation size overflow\n"); abort(); }
double *nd = (double *)realloc(v->data, (size_t)target * sizeof(double));
if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
v->data = nd; v->cap = target;
}
static void vvec_Vec_Float64_resize(VVec_Float64 *v, int64_t n, double x) {
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n < v->len) {

v->len = n;
return;
}
if (n > v->len) {
vvec_Vec_Float64_reserve(v, n - v->len);
for (int64_t i = v->len; i < n; ++i) v->data[i] = x;
v->len = n;
}
}
static void vvec_Vec_Float64_fill(VVec_Float64 *v, double x) {
for (int64_t i = 0; i < v->len; ++i) v->data[i] = x;
}
static void vvec_Vec_Float64_copy_from(VVec_Float64 *v, VVec_Float64 *src) {
if (v == src) return;
if (v->len < src->len) { fprintf(stderr, "index out of bounds\n"); abort(); }
for (int64_t i = 0; i < src->len; ++i) {
v->data[i] = src->data[i];
}
}
static void vvec_Vec_Float64_push(VVec_Float64 *v, double x) {
if (v->len == v->cap) {
int64_t ncap = v->cap ? v->cap * 2 : 4;
double *nd = (double *)realloc(v->data, (size_t)ncap * sizeof(double));
if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
v->data = nd; v->cap = ncap;
}
v->data[v->len++] = x;
}
static VOption_Float64 vvec_Vec_Float64_pop(VVec_Float64 *v) {
if (v->len == 0) { return (VOption_Float64){ .tag = 1 }; }
--v->len;
return (VOption_Float64){ .tag = 0, .u = { .v0 = { .v___0 = v->data[v->len] } } };
}
static VOption_Float64 vvec_Vec_Float64_get(VVec_Float64 *v, int64_t i) {
if (i < 0 || i >= v->len) { return (VOption_Float64){ .tag = 1 }; }
return (VOption_Float64){ .tag = 0, .u = { .v0 = { .v___0 = v->data[i] } } };
}
static int64_t vvec_Vec_Float64_len(VVec_Float64 *v) { return v->len; }
static VVec_Float64 vvec_Vec_Float64_add_scalar(VVec_Float64 *v, double s) {
VVec_Float64 r = vvec_Vec_Float64_new();
for (int64_t i = 0; i < v->len; ++i) { double x = v->data[i] + s; vvec_Vec_Float64_push(&r, x); }
return r;
}
static VVec_Int64 vvec_Vec_Float64_cast_Vec_Int64(VVec_Float64 *v) {
VVec_Int64 r = vvec_Vec_Int64_new();
for (int64_t i = 0; i < v->len; ++i) { int64_t x = v_f2i64(v->data[i]); vvec_Vec_Int64_push(&r, x); }
return r;
}
static void vvec_Vec_Float64_shuffle(VVec_Float64 *v, VRng *r) {if (v->len < 2) return;char tmp[64];for (int64_t i = v->len - 1; i > 0; --i) {int64_t j = (int64_t)(vrng_next(r) % (uint64_t)(i + 1));if ((uint64_t)sizeof(double) <= sizeof(tmp)) {memcpy(tmp, &v->data[i], sizeof(double));memcpy(&v->data[i], &v->data[j], sizeof(double));memcpy(&v->data[j], tmp, sizeof(double));} else {char *big = (char *)malloc(sizeof(double));if (!big) { fprintf(stderr, "alloc error\n"); abort(); }memcpy(big, &v->data[i], sizeof(double));memcpy(&v->data[i], &v->data[j], sizeof(double));memcpy(&v->data[j], big, sizeof(double));free(big);}}}
static VVec_Float64 vvec_Vec_Float64_sample(VVec_Float64 *v, int64_t n, VRng *r) {VVec_Float64 out = vvec_Vec_Float64_new();if (v->len == 0 || n <= 0) return out;if (n > v->len) n = v->len;int64_t *idx = (int64_t *)malloc((size_t)v->len * sizeof(int64_t));if (!idx) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t i = 0; i < v->len; ++i) idx[i] = i;for (int64_t i = 0; i < n; ++i) {int64_t j = i + (int64_t)(vrng_next(r) % (uint64_t)(v->len - i));int64_t t2 = idx[i]; idx[i] = idx[j]; idx[j] = t2;}for (int64_t i = 0; i < n; ++i) vvec_Vec_Float64_push(&out, v->data[idx[i]]);free(idx);return out;}
static void vvec_Vec_Float64_sort(VVec_Float64 *v) {if (v->len < 2) return;double *tmp = (double *)malloc((size_t)v->len * sizeof(double));if (!tmp) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t w = 1; w < v->len; w *= 2) {for (int64_t lo = 0; lo < v->len; lo += 2 * w) { int64_t mid = lo + w < v->len ? lo + w : v->len; int64_t hi = lo + 2 * w < v->len ? lo + 2 * w : v->len; int64_t i = lo, j = mid, k = lo;while (i < mid && j < hi) { if (((v->data[j]) < (v->data[i]) ? -1 : ((v->data[j]) > (v->data[i]) ? 1 : ((v->data[j]) == (v->data[i]) ? 0 : (((v->data[j]) != (v->data[j])) ? (((v->data[i]) != (v->data[i])) ? 0 : 1) : -1)))) < 0) { tmp[k++] = v->data[j]; j++; } else { tmp[k++] = v->data[i]; i++; } } while (i < mid) { tmp[k++] = v->data[i]; i++; } while (j < hi) { tmp[k++] = v->data[j]; j++; } for (k = lo; k < hi; ++k) { v->data[k] = tmp[k]; } }}free(tmp);}
static VVec_Int64 vvec_Vec_Float64_order(VVec_Float64 *v) {VVec_Int64 idx = vvec_Vec_Int64_new();for (int64_t i = 0; i < v->len; ++i) { vvec_Vec_Int64_push(&idx, i); }if (v->len < 2) return idx;int64_t *tmp = (int64_t *)malloc((size_t)v->len * sizeof(int64_t));if (!tmp) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t w = 1; w < v->len; w *= 2) {for (int64_t lo = 0; lo < v->len; lo += 2 * w) { int64_t mid = lo + w < v->len ? lo + w : v->len; int64_t hi = lo + 2 * w < v->len ? lo + 2 * w : v->len; int64_t i = lo, j = mid, k = lo;while (i < mid && j < hi) { if (((v->data[idx.data[j]]) < (v->data[idx.data[i]]) ? -1 : ((v->data[idx.data[j]]) > (v->data[idx.data[i]]) ? 1 : ((v->data[idx.data[j]]) == (v->data[idx.data[i]]) ? 0 : (((v->data[idx.data[j]]) != (v->data[idx.data[j]])) ? (((v->data[idx.data[i]]) != (v->data[idx.data[i]])) ? 0 : 1) : -1)))) < 0) { tmp[k++] = idx.data[j]; j++; } else { tmp[k++] = idx.data[i]; i++; } } while (i < mid) { tmp[k++] = idx.data[i]; i++; } while (j < hi) { tmp[k++] = idx.data[j]; j++; } for (k = lo; k < hi; ++k) { idx.data[k] = tmp[k]; } }}free(tmp);return idx;}
static VVec_Float64 vvec_Vec_Float64_slice(VVec_Float64 *v, int64_t a, int64_t b) {VVec_Float64 o = vvec_Vec_Float64_new();if (a < 0 || b < a || b > v->len) { fprintf(stderr, "index out of bounds\n"); abort(); }for (int64_t i = a; i < b; ++i) { vvec_Vec_Float64_push(&o, v->data[i]); }return o;}
static void vvec_Vec_Float64_reverse(VVec_Float64 *v) {for (int64_t i = 0, j = v->len - 1; i < j; ++i, --j) {double tmp = v->data[i]; v->data[i] = v->data[j]; v->data[j] = tmp;}}
static void v_drop_Vec_Float64(VVec_Float64 *v) {
if (v->data) {
free(v->data); v->data = NULL; v->len = 0; v->cap = 0;
}
}
static VVec_Float64 v_clone_Vec_Float64(VVec_Float64 v) {
VVec_Float64 c = {NULL, 0, 0};
if (v.len > 0) {
c.data = (double *)malloc((size_t)v.len * sizeof(double));
if (!c.data) { fprintf(stderr, "alloc error\n"); abort(); }
c.len = v.len; c.cap = v.len;
for (int64_t i = 0; i < v.len; ++i) {
c.data[i] = v.data[i];
}
}
return c;
}
static VVec_Int64 vvec_Vec_Int64_new(void) { VVec_Int64 v = {NULL, 0, 0}; return v; }
static VVec_Int64 vvec_Vec_Int64_with_capacity(int64_t n) {
VVec_Int64 v = {NULL, 0, 0};
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n == 0) return v;
if ((uint64_t)n > (uint64_t)SIZE_MAX / sizeof(int64_t)) { fprintf(stderr, "allocation size overflow\n"); abort(); }
v.data = (int64_t *)valloc_or_abort((size_t)n * sizeof(int64_t));
v.cap = n;
return v;
}
static int64_t vvec_Vec_Int64_capacity(VVec_Int64 *v) { return v->cap; }
static void vvec_Vec_Int64_reserve(VVec_Int64 *v, int64_t n) {
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n <= v->cap - v->len) return;
int64_t need = v->len + n;
if (need < v->len) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (v->cap > INT64_MAX / 2) { fprintf(stderr, "allocation size overflow\n"); abort(); }
int64_t target = v->cap ? v->cap * 2 : 4;
if (target < need) target = need;
if ((uint64_t)target > (uint64_t)SIZE_MAX / sizeof(int64_t)) { fprintf(stderr, "allocation size overflow\n"); abort(); }
int64_t *nd = (int64_t *)realloc(v->data, (size_t)target * sizeof(int64_t));
if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
v->data = nd; v->cap = target;
}
static void vvec_Vec_Int64_resize(VVec_Int64 *v, int64_t n, int64_t x) {
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n < v->len) {

v->len = n;
return;
}
if (n > v->len) {
vvec_Vec_Int64_reserve(v, n - v->len);
for (int64_t i = v->len; i < n; ++i) v->data[i] = x;
v->len = n;
}
}
static void vvec_Vec_Int64_fill(VVec_Int64 *v, int64_t x) {
for (int64_t i = 0; i < v->len; ++i) v->data[i] = x;
}
static void vvec_Vec_Int64_copy_from(VVec_Int64 *v, VVec_Int64 *src) {
if (v == src) return;
if (v->len < src->len) { fprintf(stderr, "index out of bounds\n"); abort(); }
for (int64_t i = 0; i < src->len; ++i) {
v->data[i] = src->data[i];
}
}
static void vvec_Vec_Int64_push(VVec_Int64 *v, int64_t x) {
if (v->len == v->cap) {
int64_t ncap = v->cap ? v->cap * 2 : 4;
int64_t *nd = (int64_t *)realloc(v->data, (size_t)ncap * sizeof(int64_t));
if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
v->data = nd; v->cap = ncap;
}
v->data[v->len++] = x;
}
static VOption_Int64 vvec_Vec_Int64_pop(VVec_Int64 *v) {
if (v->len == 0) { return (VOption_Int64){ .tag = 1 }; }
--v->len;
return (VOption_Int64){ .tag = 0, .u = { .v0 = { .v___0 = v->data[v->len] } } };
}
static VOption_Int64 vvec_Vec_Int64_get(VVec_Int64 *v, int64_t i) {
if (i < 0 || i >= v->len) { return (VOption_Int64){ .tag = 1 }; }
return (VOption_Int64){ .tag = 0, .u = { .v0 = { .v___0 = v->data[i] } } };
}
static int64_t vvec_Vec_Int64_len(VVec_Int64 *v) { return v->len; }
static VVec_Int64 vvec_Vec_Int64_add_scalar(VVec_Int64 *v, int64_t s) {
VVec_Int64 r = vvec_Vec_Int64_new();
for (int64_t i = 0; i < v->len; ++i) { int64_t x = v->data[i] + s; vvec_Vec_Int64_push(&r, x); }
return r;
}
static VVec_Float64 vvec_Vec_Int64_cast_Vec_Float64(VVec_Int64 *v) {
VVec_Float64 r = vvec_Vec_Float64_new();
for (int64_t i = 0; i < v->len; ++i) { double x = (double)(v->data[i]); vvec_Vec_Float64_push(&r, x); }
return r;
}
static void vvec_Vec_Int64_shuffle(VVec_Int64 *v, VRng *r) {if (v->len < 2) return;char tmp[64];for (int64_t i = v->len - 1; i > 0; --i) {int64_t j = (int64_t)(vrng_next(r) % (uint64_t)(i + 1));if ((uint64_t)sizeof(int64_t) <= sizeof(tmp)) {memcpy(tmp, &v->data[i], sizeof(int64_t));memcpy(&v->data[i], &v->data[j], sizeof(int64_t));memcpy(&v->data[j], tmp, sizeof(int64_t));} else {char *big = (char *)malloc(sizeof(int64_t));if (!big) { fprintf(stderr, "alloc error\n"); abort(); }memcpy(big, &v->data[i], sizeof(int64_t));memcpy(&v->data[i], &v->data[j], sizeof(int64_t));memcpy(&v->data[j], big, sizeof(int64_t));free(big);}}}
static VVec_Int64 vvec_Vec_Int64_sample(VVec_Int64 *v, int64_t n, VRng *r) {VVec_Int64 out = vvec_Vec_Int64_new();if (v->len == 0 || n <= 0) return out;if (n > v->len) n = v->len;int64_t *idx = (int64_t *)malloc((size_t)v->len * sizeof(int64_t));if (!idx) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t i = 0; i < v->len; ++i) idx[i] = i;for (int64_t i = 0; i < n; ++i) {int64_t j = i + (int64_t)(vrng_next(r) % (uint64_t)(v->len - i));int64_t t2 = idx[i]; idx[i] = idx[j]; idx[j] = t2;}for (int64_t i = 0; i < n; ++i) vvec_Vec_Int64_push(&out, v->data[idx[i]]);free(idx);return out;}
static void vvec_Vec_Int64_sort(VVec_Int64 *v) {if (v->len < 2) return;int64_t *tmp = (int64_t *)malloc((size_t)v->len * sizeof(int64_t));if (!tmp) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t w = 1; w < v->len; w *= 2) {for (int64_t lo = 0; lo < v->len; lo += 2 * w) { int64_t mid = lo + w < v->len ? lo + w : v->len; int64_t hi = lo + 2 * w < v->len ? lo + 2 * w : v->len; int64_t i = lo, j = mid, k = lo;while (i < mid && j < hi) { if (((v->data[j]) < (v->data[i]) ? -1 : ((v->data[j]) > (v->data[i]) ? 1 : 0)) < 0) { tmp[k++] = v->data[j]; j++; } else { tmp[k++] = v->data[i]; i++; } } while (i < mid) { tmp[k++] = v->data[i]; i++; } while (j < hi) { tmp[k++] = v->data[j]; j++; } for (k = lo; k < hi; ++k) { v->data[k] = tmp[k]; } }}free(tmp);}
static VVec_Int64 vvec_Vec_Int64_order(VVec_Int64 *v) {VVec_Int64 idx = vvec_Vec_Int64_new();for (int64_t i = 0; i < v->len; ++i) { vvec_Vec_Int64_push(&idx, i); }if (v->len < 2) return idx;int64_t *tmp = (int64_t *)malloc((size_t)v->len * sizeof(int64_t));if (!tmp) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t w = 1; w < v->len; w *= 2) {for (int64_t lo = 0; lo < v->len; lo += 2 * w) { int64_t mid = lo + w < v->len ? lo + w : v->len; int64_t hi = lo + 2 * w < v->len ? lo + 2 * w : v->len; int64_t i = lo, j = mid, k = lo;while (i < mid && j < hi) { if (((v->data[idx.data[j]]) < (v->data[idx.data[i]]) ? -1 : ((v->data[idx.data[j]]) > (v->data[idx.data[i]]) ? 1 : 0)) < 0) { tmp[k++] = idx.data[j]; j++; } else { tmp[k++] = idx.data[i]; i++; } } while (i < mid) { tmp[k++] = idx.data[i]; i++; } while (j < hi) { tmp[k++] = idx.data[j]; j++; } for (k = lo; k < hi; ++k) { idx.data[k] = tmp[k]; } }}free(tmp);return idx;}
static VVec_Int64 vvec_Vec_Int64_slice(VVec_Int64 *v, int64_t a, int64_t b) {VVec_Int64 o = vvec_Vec_Int64_new();if (a < 0 || b < a || b > v->len) { fprintf(stderr, "index out of bounds\n"); abort(); }for (int64_t i = a; i < b; ++i) { vvec_Vec_Int64_push(&o, v->data[i]); }return o;}
static void vvec_Vec_Int64_reverse(VVec_Int64 *v) {for (int64_t i = 0, j = v->len - 1; i < j; ++i, --j) {int64_t tmp = v->data[i]; v->data[i] = v->data[j]; v->data[j] = tmp;}}
static void v_drop_Vec_Int64(VVec_Int64 *v) {
if (v->data) {
free(v->data); v->data = NULL; v->len = 0; v->cap = 0;
}
}
static VVec_Int64 v_clone_Vec_Int64(VVec_Int64 v) {
VVec_Int64 c = {NULL, 0, 0};
if (v.len > 0) {
c.data = (int64_t *)malloc((size_t)v.len * sizeof(int64_t));
if (!c.data) { fprintf(stderr, "alloc error\n"); abort(); }
c.len = v.len; c.cap = v.len;
for (int64_t i = 0; i < v.len; ++i) {
c.data[i] = v.data[i];
}
}
return c;
}
static VVec_String vvec_Vec_String_new(void) { VVec_String v = {NULL, 0, 0}; return v; }
static VVec_String vvec_Vec_String_with_capacity(int64_t n) {
VVec_String v = {NULL, 0, 0};
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n == 0) return v;
if ((uint64_t)n > (uint64_t)SIZE_MAX / sizeof(VStr)) { fprintf(stderr, "allocation size overflow\n"); abort(); }
v.data = (VStr *)valloc_or_abort((size_t)n * sizeof(VStr));
v.cap = n;
return v;
}
static int64_t vvec_Vec_String_capacity(VVec_String *v) { return v->cap; }
static void vvec_Vec_String_reserve(VVec_String *v, int64_t n) {
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n <= v->cap - v->len) return;
int64_t need = v->len + n;
if (need < v->len) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (v->cap > INT64_MAX / 2) { fprintf(stderr, "allocation size overflow\n"); abort(); }
int64_t target = v->cap ? v->cap * 2 : 4;
if (target < need) target = need;
if ((uint64_t)target > (uint64_t)SIZE_MAX / sizeof(VStr)) { fprintf(stderr, "allocation size overflow\n"); abort(); }
VStr *nd = (VStr *)realloc(v->data, (size_t)target * sizeof(VStr));
if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
v->data = nd; v->cap = target;
}
static void vvec_Vec_String_resize(VVec_String *v, int64_t n, VStr x) {
if (n < 0) { fprintf(stderr, "allocation size overflow\n"); abort(); }
if (n < v->len) {
for (int64_t i = n; i < v->len; ++i) { vstr_free(&v->data[i]); }
v->len = n;
return;
}
if (n > v->len) {
vvec_Vec_String_reserve(v, n - v->len);
for (int64_t i = v->len; i < n; ++i) v->data[i] = x;
v->len = n;
}
}
static void vvec_Vec_String_fill(VVec_String *v, VStr x) {
for (int64_t i = 0; i < v->len; ++i) v->data[i] = x;
}
static void vvec_Vec_String_copy_from(VVec_String *v, VVec_String *src) {
if (v == src) return;
if (v->len < src->len) { fprintf(stderr, "index out of bounds\n"); abort(); }
for (int64_t i = 0; i < src->len; ++i) {
vstr_free(&v->data[i]); v->data[i] = vstr_clone(src->data[i]);
}
}
static void vvec_Vec_String_push(VVec_String *v, VStr x) {
if (v->len == v->cap) {
int64_t ncap = v->cap ? v->cap * 2 : 4;
VStr *nd = (VStr *)realloc(v->data, (size_t)ncap * sizeof(VStr));
if (!nd) { fprintf(stderr, "alloc error\n"); abort(); }
v->data = nd; v->cap = ncap;
}
v->data[v->len++] = x;
}
static VOption_String vvec_Vec_String_pop(VVec_String *v) {
if (v->len == 0) { return (VOption_String){ .tag = 1 }; }
--v->len;
return (VOption_String){ .tag = 0, .u = { .v0 = { .v___0 = v->data[v->len] } } };
}
static VOption_String vvec_Vec_String_get(VVec_String *v, int64_t i) {
if (i < 0 || i >= v->len) { return (VOption_String){ .tag = 1 }; }
return (VOption_String){ .tag = 0, .u = { .v0 = { .v___0 = vstr_clone(v->data[i]) } } };
}
static int64_t vvec_Vec_String_len(VVec_String *v) { return v->len; }
static void vvec_Vec_String_shuffle(VVec_String *v, VRng *r) {if (v->len < 2) return;char tmp[64];for (int64_t i = v->len - 1; i > 0; --i) {int64_t j = (int64_t)(vrng_next(r) % (uint64_t)(i + 1));if ((uint64_t)sizeof(VStr) <= sizeof(tmp)) {memcpy(tmp, &v->data[i], sizeof(VStr));memcpy(&v->data[i], &v->data[j], sizeof(VStr));memcpy(&v->data[j], tmp, sizeof(VStr));} else {char *big = (char *)malloc(sizeof(VStr));if (!big) { fprintf(stderr, "alloc error\n"); abort(); }memcpy(big, &v->data[i], sizeof(VStr));memcpy(&v->data[i], &v->data[j], sizeof(VStr));memcpy(&v->data[j], big, sizeof(VStr));free(big);}}}
static VVec_String vvec_Vec_String_sample(VVec_String *v, int64_t n, VRng *r) {VVec_String out = vvec_Vec_String_new();if (v->len == 0 || n <= 0) return out;if (n > v->len) n = v->len;int64_t *idx = (int64_t *)malloc((size_t)v->len * sizeof(int64_t));if (!idx) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t i = 0; i < v->len; ++i) idx[i] = i;for (int64_t i = 0; i < n; ++i) {int64_t j = i + (int64_t)(vrng_next(r) % (uint64_t)(v->len - i));int64_t t2 = idx[i]; idx[i] = idx[j]; idx[j] = t2;}for (int64_t i = 0; i < n; ++i) vvec_Vec_String_push(&out, vstr_clone(v->data[idx[i]]));free(idx);return out;}
static void vvec_Vec_String_sort(VVec_String *v) {if (v->len < 2) return;VStr *tmp = (VStr *)malloc((size_t)v->len * sizeof(VStr));if (!tmp) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t w = 1; w < v->len; w *= 2) {for (int64_t lo = 0; lo < v->len; lo += 2 * w) { int64_t mid = lo + w < v->len ? lo + w : v->len; int64_t hi = lo + 2 * w < v->len ? lo + 2 * w : v->len; int64_t i = lo, j = mid, k = lo;while (i < mid && j < hi) { if (((vstr_lt(v->data[j], v->data[i])) ? -1 : ((vstr_lt(v->data[i], v->data[j])) ? 1 : 0)) < 0) { tmp[k++] = v->data[j]; j++; } else { tmp[k++] = v->data[i]; i++; } } while (i < mid) { tmp[k++] = v->data[i]; i++; } while (j < hi) { tmp[k++] = v->data[j]; j++; } for (k = lo; k < hi; ++k) { v->data[k] = tmp[k]; } }}free(tmp);}
static VVec_Int64 vvec_Vec_String_order(VVec_String *v) {VVec_Int64 idx = vvec_Vec_Int64_new();for (int64_t i = 0; i < v->len; ++i) { vvec_Vec_Int64_push(&idx, i); }if (v->len < 2) return idx;int64_t *tmp = (int64_t *)malloc((size_t)v->len * sizeof(int64_t));if (!tmp) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t w = 1; w < v->len; w *= 2) {for (int64_t lo = 0; lo < v->len; lo += 2 * w) { int64_t mid = lo + w < v->len ? lo + w : v->len; int64_t hi = lo + 2 * w < v->len ? lo + 2 * w : v->len; int64_t i = lo, j = mid, k = lo;while (i < mid && j < hi) { if (((vstr_lt(v->data[idx.data[j]], v->data[idx.data[i]])) ? -1 : ((vstr_lt(v->data[idx.data[i]], v->data[idx.data[j]])) ? 1 : 0)) < 0) { tmp[k++] = idx.data[j]; j++; } else { tmp[k++] = idx.data[i]; i++; } } while (i < mid) { tmp[k++] = idx.data[i]; i++; } while (j < hi) { tmp[k++] = idx.data[j]; j++; } for (k = lo; k < hi; ++k) { idx.data[k] = tmp[k]; } }}free(tmp);return idx;}
static VVec_String vvec_Vec_String_slice(VVec_String *v, int64_t a, int64_t b) {VVec_String o = vvec_Vec_String_new();if (a < 0 || b < a || b > v->len) { fprintf(stderr, "index out of bounds\n"); abort(); }for (int64_t i = a; i < b; ++i) { vvec_Vec_String_push(&o, vstr_clone(v->data[i])); }return o;}
static void vvec_Vec_String_reverse(VVec_String *v) {for (int64_t i = 0, j = v->len - 1; i < j; ++i, --j) {VStr tmp = v->data[i]; v->data[i] = v->data[j]; v->data[j] = tmp;}}
static void v_drop_Vec_String(VVec_String *v) {
if (v->data) {
for (int64_t i = 0; i < v->len; ++i) { vstr_free(&v->data[i]); }
free(v->data); v->data = NULL; v->len = 0; v->cap = 0;
}
}
static VVec_String v_clone_Vec_String(VVec_String v) {
VVec_String c = {NULL, 0, 0};
if (v.len > 0) {
c.data = (VStr *)malloc((size_t)v.len * sizeof(VStr));
if (!c.data) { fprintf(stderr, "alloc error\n"); abort(); }
c.len = v.len; c.cap = v.len;
for (int64_t i = 0; i < v.len; ++i) {
c.data[i] = vstr_clone(v.data[i]);
}
}
return c;
}
static int64_t vstr_len(VStr v) { return v.s ? v.len : 0; }
static int64_t vstr_nchars(VStr v) {
int64_t n = v.s ? v.len : 0, c = 0, i = 0;
while (i < n) {{
unsigned char b = (unsigned char)v.s[i];
int64_t w = 1;
if (b < 0x80) w = 1;
else if ((b & 0xE0) == 0xC0) w = 2;
else if ((b & 0xF0) == 0xE0) w = 3;
else if ((b & 0xF8) == 0xF0) w = 4;
int64_t k = 1;
while (k < w && i + k < n && (((unsigned char)v.s[i + k] & 0xC0) == 0x80)) k++;
if (k < w) i += 1; else i += w;
c++;
}}
return c;
}
static VStr vstr_case(VStr v, int up) {
int64_t n = v.s ? v.len : 0;
char *p = (char *)malloc((size_t)n + 1);
if (!p) {{ fprintf(stderr, "alloc error\n"); abort(); }}
for (int64_t i = 0; i < n;) {{
unsigned char b = (unsigned char)v.s[i];
if (up && b >= 'a' && b <= 'z') {{ p[i] = (char)(b - 32); i++; }}
else if (!up && b >= 'A' && b <= 'Z') {{ p[i] = (char)(b + 32); i++; }}
else if (i + 1 < n && b == 0xC3) {{
unsigned char c2 = (unsigned char)v.s[i + 1];
if (up && c2 >= 0xA0 && c2 <= 0xBE && c2 != 0xB7) {{ p[i] = (char)b; p[i + 1] = (char)(c2 - 32); i += 2; }}
else if (!up && c2 >= 0x80 && c2 <= 0x9E && c2 != 0x97) {{ p[i] = (char)b; p[i + 1] = (char)(c2 + 32); i += 2; }}
else {{ p[i] = (char)b; i++; }}
}} else {{ p[i] = (char)b; i++; }}
}}
p[n] = '\0';
return (VStr){p, n};
}
static VStr vstr_to_upper(VStr v) { return vstr_case(v, 1); }
static VStr vstr_to_lower(VStr v) { return vstr_case(v, 0); }
static int64_t vstr_byte_at(VStr v, int64_t i) {
int64_t n = v.s ? v.len : 0;
if (i < 0 || i >= n) { fprintf(stderr, "index out of bounds\n"); abort(); }
return (int64_t)((unsigned char)v.s[i]);
}
static VStr vstr_slice(VStr v, int64_t a, int64_t b) {
int64_t n = v.s ? v.len : 0;
if (a < 0 || b < a || b > n) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t len = b - a;
char *p = (char *)malloc((size_t)len + 1);
if (!p) { fprintf(stderr, "alloc error\n"); abort(); }
if (len) memcpy(p, v.s + a, (size_t)len);
p[len] = '\0';
return (VStr){p, len};
}
static VVec_String vstr_split(VStr v, VStr d) {VVec_String out = vvec_Vec_String_new();char sep = (d.s && d.len > 0) ? d.s[0] : '\0';int64_t n = v.s ? v.len : 0;int64_t start = 0;for (int64_t i = 0; i <= n; ++i) {if (i == n || (sep != '\0' && v.s[i] == sep)) {int64_t len = i - start;char *p = (char *)malloc((size_t)len + 1);if (!p) { fprintf(stderr, "alloc error\n"); abort(); }if (len) memcpy(p, v.s + start, (size_t)len);p[len] = '\0';vvec_Vec_String_push(&out, (VStr){p, len});start = i + 1;}}return out;}
static VOption_Int64 vstr_parse_int(VStr v) {int64_t n = v.s ? v.len : 0;int64_t i = 0;int neg = 0;if (i < n && (v.s[i] == '+' || v.s[i] == '-')) { neg = (v.s[i] == '-'); i++; }if (i >= n) return (VOption_Int64){ .tag = 1 };uint64_t acc = 0;for (; i < n; i++) {if (v.s[i] < '0' || v.s[i] > '9') return (VOption_Int64){ .tag = 1 };unsigned d = (unsigned)(v.s[i] - '0');if (acc > (18446744073709551615ULL - d) / 10) return (VOption_Int64){ .tag = 1 };acc = acc * 10 + d;}if (!neg && acc > 9223372036854775807ULL) return (VOption_Int64){ .tag = 1 };if (neg && acc > 9223372036854775808ULL) return (VOption_Int64){ .tag = 1 };int64_t val = neg ? (int64_t)(~acc + 1) : (int64_t)acc;return (VOption_Int64){ .tag = 0, .u = { .v0 = { .v___0 = val } } };}
static VOption_Float64 vstr_parse_float(VStr v) {int64_t n = v.s ? v.len : 0;if (n == 0) return (VOption_Float64){ .tag = 1 };char *p = (char *)malloc((size_t)n + 1);if (!p) { fprintf(stderr, "alloc error\n"); abort(); }memcpy(p, v.s, (size_t)n);p[n] = '\0';char *end = 0;double d = strtod(p, &end);int ok = (end != p && *end == '\0');free(p);if (!ok) return (VOption_Float64){ .tag = 1 };return (VOption_Float64){ .tag = 0, .u = { .v0 = { .v___0 = d } } };}
static VResult_String_String v_read_file_wrap(VStr path) {VFileOut o = v_read_file(path);if (o.has_err) return (VResult_String_String){ .tag = 1, .u = { .v1 = { .v___0 = o.err } } };return (VResult_String_String){ .tag = 0, .u = { .v0 = { .v___0 = o.text } } };}
static VResult_String_String v_read_file_limit_wrap(VStr path, int64_t max_bytes) {VFileOut o = v_read_file_limit(path, max_bytes);if (o.has_err) return (VResult_String_String){ .tag = 1, .u = { .v1 = { .v___0 = o.err } } };return (VResult_String_String){ .tag = 0, .u = { .v0 = { .v___0 = o.text } } };}
static VResult_String_String v_bytes_to_string_wrap(VVec_Int64 v) {if (v.len < 0 || v.len == INT64_MAX) return (VResult_String_String){ .tag = 1, .u = { .v1 = { .v___0 = vstr_from_c("invalid byte length") } } };for (int64_t i = 0; i < v.len; ++i) {if (v.data[i] < 0 || v.data[i] > 255) return (VResult_String_String){ .tag = 1, .u = { .v1 = { .v___0 = vstr_from_c("byte out of range") } } };}char *p = (char *)malloc((size_t)v.len + 1);if (!p) { fprintf(stderr, "alloc error\n"); abort(); }for (int64_t i = 0; i < v.len; ++i) p[i] = (char)(unsigned char)v.data[i];p[v.len] = '\0';return (VResult_String_String){ .tag = 0, .u = { .v0 = { .v___0 = (VStr){p, v.len} } } };}
static VResult_Vec_Vec_String_String v_csv_rows_wrap(VStr content, int strict) {VCsvTable t = {NULL, 0, 0};VStr emsg = {NULL, 0};int64_t bad = vcsv_run(&t, NULL, content.s ? content.s : "", content.s ? content.len : 0, strict ? 0 : 1, &emsg);if (bad) { vcsv_free_table(&t); return (VResult_Vec_Vec_String_String){ .tag = 1, .u = { .v1 = { .v___0 = emsg } } }; }VVec_Vec_String rows;rows.data = (VVec_String *)t.rows;rows.len = t.nrows;rows.cap = t.caprows;return (VResult_Vec_Vec_String_String){ .tag = 0, .u = { .v0 = { .v___0 = rows } } };}
static VVec_Int64 v_csv_bad_rows_wrap(VStr content) {VCsvTable t = {NULL, 0, 0};VBadRows bad = {NULL, 0, 0};VStr dummy = {NULL, 0};vcsv_run(&t, &bad, content.s ? content.s : "", content.s ? content.len : 0, 1, &dummy);vcsv_free_table(&t);VVec_Int64 out;out.data = bad.rows;out.len = bad.n;out.cap = bad.cap;return out;}
static VResult_Vec_Vec_String_String v_json_rows_wrap(VStr content) {VCsvTable t = {NULL, 0, 0};VStr emsg = {NULL, 0};int64_t bad = vjson_parse(&t, content.s ? content.s : "", content.s ? content.len : 0, &emsg);if (bad) { vcsv_free_table(&t); return (VResult_Vec_Vec_String_String){ .tag = 1, .u = { .v1 = { .v___0 = emsg } } }; }VVec_Vec_String rows;rows.data = (VVec_String *)t.rows;rows.len = t.nrows;rows.cap = t.caprows;return (VResult_Vec_Vec_String_String){ .tag = 0, .u = { .v0 = { .v___0 = rows } } };}
typedef struct { double *a; int64_t n; int64_t nb; int64_t tid; int64_t nt; double *partials; } VParSumTask;static void *vpar_sum_work(void *p) {VParSumTask *t = (VParSumTask *)p;for (int64_t b = t->tid; b < t->nb; b += t->nt) {int64_t lo = b * 4096; int64_t hi = lo + 4096;if (hi > t->n) hi = t->n;double s = 0.0;for (int64_t i = lo; i < hi; i++) s += t->a[i];t->partials[b] = s;} return NULL; }static double v_par_sum_wrap(VVec_Float64 *v, int64_t nt) {double *a = (v && v->data) ? v->data : NULL;int64_t n = (v && a) ? v->len : 0;if (n <= 0) return 0.0;if (nt < 1) nt = 1;int64_t nb = (n + 4095) / 4096;if (nt > nb) nt = nb;double *partials = (double *)malloc((size_t)nb * sizeof(double));if (!partials) { fprintf(stderr, "alloc error\n"); abort(); }if (nt == 1) {VParSumTask one = {a, n, nb, 0, 1, partials};vpar_sum_work(&one);} else {pthread_t *ths = (pthread_t *)malloc((size_t)nt * sizeof(pthread_t));VParSumTask *tasks = (VParSumTask *)malloc((size_t)nt * sizeof(VParSumTask));if (!ths || !tasks) { fprintf(stderr, "alloc error\n"); abort(); }int64_t started = 0; int failed = 0;for (int64_t t = 0; t < nt; t++) {tasks[t] = (VParSumTask){a, n, nb, t, nt, partials};if (pthread_create(&ths[t], NULL, vpar_sum_work, &tasks[t]) != 0) { failed = 1; break; }started++; }for (int64_t t = 0; t < started; t++) pthread_join(ths[t], NULL);if (failed) {for (int64_t b = 0; b < nb; b++) {int64_t lo = b * 4096; int64_t hi = lo + 4096;if (hi > n) hi = n;double s = 0.0;for (int64_t i = lo; i < hi; i++) s += a[i];partials[b] = s; } }free(ths); free(tasks); }double total = 0.0;for (int64_t b = 0; b < nb; b++) total += partials[b];free(partials); return total; }
typedef struct { double *a; double *o; int64_t n; int64_t nb; int64_t tid; int64_t nt; double (*f)(double); } VParMapTask;static void *vpar_map_work(void *p) {VParMapTask *t = (VParMapTask *)p;for (int64_t b = t->tid; b < t->nb; b += t->nt) {int64_t lo = b * 4096; int64_t hi = lo + 4096;if (hi > t->n) hi = t->n;for (int64_t i = lo; i < hi; i++) t->o[i] = t->f(t->a[i]);} return NULL; }static VVec_Float64 v_par_map_wrap(VVec_Float64 *v, double (*f)(double), int64_t nt) {double *a = (v && v->data) ? v->data : NULL;int64_t n = (v && a) ? v->len : 0;VVec_Float64 o = vvec_Vec_Float64_new();if (n <= 0) return o;o.data = (double *)malloc((size_t)n * sizeof(double));if (!o.data) { fprintf(stderr, "alloc error\n"); abort(); }o.len = n; o.cap = n;if (nt < 1) nt = 1;int64_t nb = (n + 4095) / 4096;if (nt > nb) nt = nb;if (nt == 1) {VParMapTask one = {a, o.data, n, nb, 0, 1, f};vpar_map_work(&one);} else {pthread_t *ths = (pthread_t *)malloc((size_t)nt * sizeof(pthread_t));VParMapTask *tasks = (VParMapTask *)malloc((size_t)nt * sizeof(VParMapTask));if (!ths || !tasks) { fprintf(stderr, "alloc error\n"); abort(); }int64_t started = 0; int failed = 0;for (int64_t t = 0; t < nt; t++) {tasks[t] = (VParMapTask){a, o.data, n, nb, t, nt, f};if (pthread_create(&ths[t], NULL, vpar_map_work, &tasks[t]) != 0) { failed = 1; break; }started++; }for (int64_t t = 0; t < started; t++) pthread_join(ths[t], NULL);if (failed) {for (int64_t i = 0; i < n; i++) o.data[i] = f(a[i]); }free(ths); free(tasks); }return o; }
static VVec_Int64 v_seq_wrap(int64_t lo, int64_t hi, int64_t by) {VVec_Int64 o = vvec_Vec_Int64_new();if (by == 0) { fprintf(stderr, "seq step is zero\n"); abort(); }if ((by > 0 && lo <= hi) || (by < 0 && lo >= hi)) {int64_t x = lo;for (;;) { vvec_Vec_Int64_push(&o, x); if (x == hi) break; if ((by > 0 && x > hi - by) || (by < 0 && x < hi - by)) break; x += by; } }return o; }
static VOption_String vsys_getenv(VStr k) {
    if (!k.s) return (VOption_String){ .tag = 1 };
    const char *v = getenv(k.s);
    if (!v) return (VOption_String){ .tag = 1 };
    return (VOption_String){ .tag = 0, .u = { .v0 = { .v___0 = vstr_from_c(v) } } };
}
static int32_t v_pt__classify__gesture_a4_fn(double v_dx__px, double v_dy__px, double v_dt__ms, double v_sheet__h__px);
static int32_t v_pt__classify__link_a4_fn(VStr v_source__host, VStr v_target__host, VStr v_target__url, int v_peek__external__only);
static VStr v_pt__layout__trail_a1_fn(VStr v_serialized);
static VStr v_pt__collect__branch_a2_fn(VStr v_serialized, int64_t v_root__tab__id);
static VStr v_pt__watchpin__diff_a3_fn(VStr v_prev__text, VStr v_prev__hash, VStr v_next__text);
static VStr v_pt__crystallize_a2_fn(VStr v_trail__title, VStr v_serialized__entries);
static int32_t v_peek__policy___classify__peek__gesture_a4_fn(double v_dx__px, double v_dy__px, double v_dt__ms, double v_sheet__h__px);
static int v_peek__policy___is__excluded__from__peek_a2_fn(VStr v_url, VStr v_host);
static int32_t v_peek__policy___classify__link__action_a4_fn(VStr v_source__host, VStr v_target__host, VStr v_target__url, int v_peek__external__only);
static int v_std_str___str__match__at_a3_fn(VStr v_h, int64_t v_at, VStr v_n);
static int v_std_str___str__contains_a2_fn(VStr v_h, VStr v_n);
static int v_std_str___str__starts__with_a2_fn(VStr v_h, VStr v_pre);
static int v_std_str___str__ends__with_a2_fn(VStr v_h, VStr v_suf);
static VStr v_std_str___str__replace_a3_fn(VStr v_h, VStr v_from, VStr v_to);
static VStr v_std_str___str__substring_a3_fn(VStr v_s, int64_t v_start, int64_t v_stop);
static int64_t v_trail__graph___find__index_a2_fn(VVec_Int64 v_ids, int64_t v_target);
static Vtrail_graph__LayoutAcc v_trail__graph___dfs__layout_a9_fn(int64_t v_idx, int64_t v_depth, int64_t v_root__id, int v_hidden, VVec_Int64 v_ids, VVec_Int64 v_parents, VVec_Bool v_collapsed, VVec_Bool v_visited, VVec_String v_out__lines);
static VStr v_trail__graph___layout__trail__graph_a1_fn(VStr v_serialized);
static Vtrail_graph__BranchAcc v_trail__graph___dfs__branch_a5_fn(int64_t v_idx, VVec_Int64 v_ids, VVec_Int64 v_parents, VVec_Bool v_visited, VVec_Int64 v_out__ids);
static VStr v_trail__graph___collect__branch__ids_a2_fn(VStr v_serialized, int64_t v_root__tab__id);
static VStr v_watchpin__diff___normalize__watchpin__text_a1_fn(VStr v_raw);
static VStr v_watchpin__diff___fnv1a__hash__str_a1_fn(VStr v_text);
static double v_watchpin__diff___extract__first__number_a1_fn(VStr v_text);
static VStr v_watchpin__diff___evaluate__watchpin__diff_a3_fn(VStr v_prev__text, VStr v_prev__hash, VStr v_next__text);
static Vstd_provenance__Provenance v_std_provenance___provenance__of__text_a2_fn(VStr v_source, VStr v_content);
static VResult_std_provenance__Provenance_String v_std_provenance___provenance__of__file_a1_fn(VStr v_path);
static Vstd_provenance__Provenance v_std_provenance___provenance__log_a2_fn(Vstd_provenance__Provenance * v_p, VStr v_op);
static Vstd_provenance__TracedFrame v_std_provenance___trace__frame_a2_fn(Vstd_frame__DynamicFrame v_frame, Vstd_provenance__Provenance v_prov);
static Vstd_provenance__TracedFrame v_std_provenance___trace__log_a2_fn(Vstd_provenance__TracedFrame v_t, VStr v_op);
static VStr v_std_provenance___prov__report_a1_fn(Vstd_provenance__Provenance * v_p);
static Vstd_frame__DynamicFrame v_std_frame___frame__from__table_a1_fn(Vstd_csv__CsvTable v_t);
static int64_t v_std_frame___frame__nrows_a1_fn(Vstd_frame__DynamicFrame * v_f);
static int64_t v_std_frame___frame__ncols_a1_fn(Vstd_frame__DynamicFrame * v_f);
static VVec_String v_std_frame___frame__names_a1_fn(Vstd_frame__DynamicFrame * v_f);
static VOption_Vec_String v_std_frame___frame__col_a2_fn(Vstd_frame__DynamicFrame * v_f, VStr v_name);
static Vstd_frame__DynamicFrame v_std_frame___frame__select_a2_fn(Vstd_frame__DynamicFrame * v_f, VVec_String v_names);
static VVec_Int64 v_std_frame___kept__indices_a2_fn(VVec_Bool v_mask, int64_t v_nrows);
static Vstd_frame__DynamicFrame v_std_frame___frame__filter__mask_a2_fn(Vstd_frame__DynamicFrame * v_f, VVec_Bool v_mask);
static Vstd_frame__DynamicFrame v_std_frame___frame__group__count_a2_fn(Vstd_frame__DynamicFrame * v_f, VStr v_key);
static Vstd_frame__DynamicFrame v_std_frame___frame__group__sum_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_key, VStr v_value);
static Vstd_frame__DynamicFrame v_std_frame___frame__group__mean_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_key, VStr v_value);
static int64_t v_std_frame___col__index_a2_fn(VVec_String v_names, VStr v_want);
static Vstd_frame__JoinAudit v_std_frame___join__audit__new_a6_fn(int64_t v_matched, int64_t v_left__only, int64_t v_right__only, int64_t v_left__rows, int64_t v_right__rows, int64_t v_out__rows);
static VStr v_std_frame___audit__summary_a1_fn(Vstd_frame__JoinAudit * v_a);
static VResult_std_frame__JoinResult_String v_std_frame___join__core_a5_fn(Vstd_frame__DynamicFrame * v_left, VStr v_lkey, Vstd_frame__DynamicFrame * v_right, VStr v_rkey, int v_keep__left);
static VResult_std_frame__JoinResult_String v_std_frame___frame__join__inner_a4_fn(Vstd_frame__DynamicFrame * v_left, VStr v_lkey, Vstd_frame__DynamicFrame * v_right, VStr v_rkey);
static VResult_std_frame__JoinResult_String v_std_frame___frame__join__left_a4_fn(Vstd_frame__DynamicFrame * v_left, VStr v_lkey, Vstd_frame__DynamicFrame * v_right, VStr v_rkey);
static VVec_String v_std_frame___strcol__of_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_col, int64_t v_n);
static VVec_Float64 v_std_frame___numcol__of_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_col, int64_t v_n);
static int v_std_frame___is__nan_a1_fn(double v_x);
static double v_std_frame___agg__mean_a1_fn(VVec_Float64 v_v);
static double v_std_frame___agg__sum_a1_fn(VVec_Float64 v_v);
static double v_std_frame___agg__min_a1_fn(VVec_Float64 v_v);
static double v_std_frame___agg__max_a1_fn(VVec_Float64 v_v);
static VVec_String v_std_frame___eval__arith_a4_fn(VVec_Float64 v_a, VVec_Float64 v_b, int64_t v_op, int64_t v_n);
static VVec_String v_std_frame___broadcast_a2_fn(VStr v_s, int64_t v_n);
static VVec_String v_std_frame___lag__col_a3_fn(VVec_String v_v, int64_t v_k, int64_t v_n);
static VVec_String v_std_frame___lead__col_a3_fn(VVec_String v_v, int64_t v_k, int64_t v_n);
static VVec_String v_std_frame___rownum__col_a1_fn(int64_t v_n);
static VVec_String v_std_frame___cumsum__col_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_col, int64_t v_n);
static VVec_String v_std_frame___rank__col_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_col, int64_t v_n);
static VVec_String v_std_frame___eval__colexpr_a3_fn(Vstd_frame__DynamicFrame * v_f, Vstd_frame__ColExpr v_e, int64_t v_n);
static Vstd_frame__DynamicFrame v_std_frame___frame__mutate_a3_fn(Vstd_frame__DynamicFrame v_f, VStr v_name, Vstd_frame__ColExpr v_e);
static Vstd_frame__DynamicFrame v_std_frame___frame__summarise_a3_fn(Vstd_frame__DynamicFrame v_f, VStr v_name, Vstd_frame__ColExpr v_e);
static Vstd_frame__DynamicFrame v_std_frame___frame__arrange_a3_fn(Vstd_frame__DynamicFrame v_f, VStr v_col, int v_asc);
static Vstd_frame__DynamicFrame v_std_frame___frame__drop__na_a2_fn(Vstd_frame__DynamicFrame v_f, VStr v_col);
static Vstd_frame__DynamicFrame v_std_frame___frame__fill__na_a3_fn(Vstd_frame__DynamicFrame v_f, VStr v_col, VStr v_fill);
static VStr v_std_frame___frame__describe_a2_fn(Vstd_frame__DynamicFrame * v_f, VStr v_col);
static Vstd_frame__DynamicFrame v_std_frame___frame__cut_a4_fn(Vstd_frame__DynamicFrame v_f, VStr v_src, VStr v_name, VVec_Float64 v_breaks);
static Vstd_frame__DynamicFrame v_std_frame___frame__crosstab_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_a, VStr v_b);
static Vstd_frame__DynamicFrame v_std_frame___frame__pivot__longer_a4_fn(Vstd_frame__DynamicFrame v_f, VVec_String v_cols, VStr v_name__col, VStr v_value__col);
static Vstd_frame__DynamicFrame v_std_frame___frame__qcut_a4_fn(Vstd_frame__DynamicFrame v_f, VStr v_src, VStr v_name, int64_t v_q);
static Vstd_frame__DynamicFrame v_std_frame___frame__pivot__wider_a4_fn(Vstd_frame__DynamicFrame * v_f, VStr v_id, VStr v_key, VStr v_vcol);
static int v_std_csv___is__na_a1_fn(VStr * v_s);
static VResult_std_csv__CsvTable_String v_std_csv___build__table_a2_fn(VVec_Vec_String v_rows, int v_skip__ragged);
static VResult_std_csv__CsvTable_String v_std_csv___read__csv_a2_fn(VStr v_path, int v_strict);
static VResult_std_csv__CsvTable_String v_std_csv___read__csv__lenient_a2_fn(VStr v_path, int64_t v_max__bad);
static VResult_std_csv__CsvTable_String v_std_csv___read__json_a1_fn(VStr v_path);
static VVec_String v_std_csv___infer__schema__ex_a2_fn(Vstd_csv__CsvTable * v_t, int v_detect__bool);
static VVec_String v_std_csv___infer__schema_a1_fn(Vstd_csv__CsvTable * v_t);
static VStr v_crystallize__digest___crystallize__trail_a2_fn(VStr v_trail__title, VStr v_serialized__entries);
static int32_t v_pt__classify__gesture_a4_fn(double v_dx__px, double v_dy__px, double v_dt__ms, double v_sheet__h__px) {
int32_t _vt1 = v_peek__policy___classify__peek__gesture_a4_fn(v_dx__px, v_dy__px, v_dt__ms, v_sheet__h__px);
return _vt1;
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int32_t v_pt__classify__link_a4_fn(VStr v_source__host, VStr v_target__host, VStr v_target__url, int v_peek__external__only) {
int32_t _vt2 = v_peek__policy___classify__link__action_a4_fn(v_source__host, v_target__host, v_target__url, v_peek__external__only);
v_source__host.s = NULL;
v_target__host.s = NULL;
v_target__url.s = NULL;
vstr_free(&v_target__url);
vstr_free(&v_target__host);
vstr_free(&v_source__host);
return _vt2;
vstr_free(&v_target__url);
vstr_free(&v_target__host);
vstr_free(&v_source__host);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_pt__layout__trail_a1_fn(VStr v_serialized) {
VStr _vt3 = v_trail__graph___layout__trail__graph_a1_fn(v_serialized);
VStr _vt4 = _vt3;
v_serialized.s = NULL;
_vt3.s = NULL;
vstr_free(&_vt3);
vstr_free(&v_serialized);
return _vt4;
vstr_free(&v_serialized);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_pt__collect__branch_a2_fn(VStr v_serialized, int64_t v_root__tab__id) {
VStr _vt5 = v_trail__graph___collect__branch__ids_a2_fn(v_serialized, v_root__tab__id);
VStr _vt6 = _vt5;
v_serialized.s = NULL;
_vt5.s = NULL;
vstr_free(&_vt5);
vstr_free(&v_serialized);
return _vt6;
vstr_free(&v_serialized);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_pt__watchpin__diff_a3_fn(VStr v_prev__text, VStr v_prev__hash, VStr v_next__text) {
VStr _vt7 = v_watchpin__diff___evaluate__watchpin__diff_a3_fn(v_prev__text, v_prev__hash, v_next__text);
VStr _vt8 = _vt7;
v_next__text.s = NULL;
v_prev__text.s = NULL;
v_prev__hash.s = NULL;
_vt7.s = NULL;
vstr_free(&_vt7);
vstr_free(&v_next__text);
vstr_free(&v_prev__hash);
vstr_free(&v_prev__text);
return _vt8;
vstr_free(&v_next__text);
vstr_free(&v_prev__hash);
vstr_free(&v_prev__text);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_pt__crystallize_a2_fn(VStr v_trail__title, VStr v_serialized__entries) {
VStr _vt9 = v_crystallize__digest___crystallize__trail_a2_fn(v_trail__title, v_serialized__entries);
VStr _vt10 = _vt9;
v_serialized__entries.s = NULL;
v_trail__title.s = NULL;
_vt9.s = NULL;
vstr_free(&_vt9);
vstr_free(&v_serialized__entries);
vstr_free(&v_trail__title);
return _vt10;
vstr_free(&v_serialized__entries);
vstr_free(&v_trail__title);
{ fprintf(stderr, "missing return\n"); abort(); }
}

int main(int argc, char **argv) {
if (((v_pt__classify__gesture_a4_fn(200.0, 10.0, 150.0, 1000.0)) != ((int32_t)3))) {
int32_t _vt11 = (int32_t)1;
return _vt11;
}
if (((v_pt__classify__gesture_a4_fn(0.0, 350.0, 200.0, 1000.0)) != ((int32_t)1))) {
int32_t _vt12 = (int32_t)2;
return _vt12;
}
if (((v_pt__classify__gesture_a4_fn(0.0, (-(180.0)), 150.0, 1000.0)) != ((int32_t)2))) {
int32_t _vt13 = (int32_t)3;
return _vt13;
}
VStr _vt14 = vstr_from_bytes("google.com", 10);
VStr _vt15 = vstr_from_bytes("example.com", 11);
VStr _vt16 = vstr_from_bytes("https://example.com/a", 21);
if (((v_pt__classify__link_a4_fn(_vt14, _vt15, _vt16, 1)) != ((int32_t)1))) {
_vt14.s = NULL;
_vt15.s = NULL;
_vt16.s = NULL;
vstr_free(&_vt16);
vstr_free(&_vt15);
vstr_free(&_vt14);
int32_t _vt17 = (int32_t)4;
return _vt17;
}
_vt14.s = NULL;
_vt15.s = NULL;
_vt16.s = NULL;
vstr_free(&_vt16);
vstr_free(&_vt15);
vstr_free(&_vt14);
VStr _vt18 = vstr_from_bytes("google.com", 10);
VStr _vt19 = vstr_from_bytes("accounts.google.com", 19);
VStr _vt20 = vstr_from_bytes("https://accounts.google.com/signin", 34);
if (((v_pt__classify__link_a4_fn(_vt18, _vt19, _vt20, 1)) != ((int32_t)2))) {
_vt18.s = NULL;
_vt19.s = NULL;
_vt20.s = NULL;
vstr_free(&_vt20);
vstr_free(&_vt19);
vstr_free(&_vt18);
int32_t _vt21 = (int32_t)5;
return _vt21;
}
_vt18.s = NULL;
_vt19.s = NULL;
_vt20.s = NULL;
vstr_free(&_vt20);
vstr_free(&_vt19);
vstr_free(&_vt18);
VStr _vt22 = vstr_from_bytes("1|-1|0\n2|1|0\n3|2|0\n4|-1|0", 25);
VStr v_graph = _vt22;
_vt22.s = NULL;
vstr_free(&_vt22);
VStr _vt23 = vstr_clone(v_graph);
VStr _vt24 = v_pt__layout__trail_a1_fn(_vt23);
VStr v_layout = _vt24;
_vt23.s = NULL;
_vt24.s = NULL;
vstr_free(&_vt24);
vstr_free(&_vt23);
if (((vstr_len(v_layout)) == ((0LL)))) {
int32_t _vt25 = (int32_t)6;
vstr_free(&v_layout);
vstr_free(&v_graph);
return _vt25;
}
VStr _vt26 = v_pt__collect__branch_a2_fn(v_graph, (1LL));
VStr v_branch = _vt26;
v_graph.s = NULL;
_vt26.s = NULL;
vstr_free(&_vt26);
VStr _vt27 = vstr_from_bytes("1,2,3", 5);
if ((!vstr_eq(v_branch, _vt27))) {
vstr_free(&_vt27);
int32_t _vt28 = (int32_t)7;
vstr_free(&v_branch);
vstr_free(&v_layout);
vstr_free(&v_graph);
return _vt28;
}
vstr_free(&_vt27);
VStr _vt29 = vstr_from_bytes("$199.99", 7);
VStr _vt30 = vstr_from_bytes("0", 1);
VStr _vt31 = vstr_from_bytes("$149.99", 7);
VStr _vt32 = v_pt__watchpin__diff_a3_fn(_vt29, _vt30, _vt31);
VStr v_d1 = _vt32;
_vt29.s = NULL;
_vt30.s = NULL;
_vt31.s = NULL;
_vt32.s = NULL;
vstr_free(&_vt32);
vstr_free(&_vt31);
vstr_free(&_vt30);
vstr_free(&_vt29);
if (((vstr_len(v_d1)) < ((10LL)))) {
int32_t _vt33 = (int32_t)8;
vstr_free(&v_d1);
vstr_free(&v_branch);
vstr_free(&v_layout);
vstr_free(&v_graph);
return _vt33;
}
VStr _vt34 = vstr_from_bytes("Research", 8);
VStr _vt35 = vstr_from_bytes("Page A\thttps://a.test\tNote A\nPage A\thttps://a.test\tNote A", 57);
VStr _vt36 = v_pt__crystallize_a2_fn(_vt34, _vt35);
VStr v_card = _vt36;
_vt34.s = NULL;
_vt35.s = NULL;
_vt36.s = NULL;
vstr_free(&_vt36);
vstr_free(&_vt35);
vstr_free(&_vt34);
if (((vstr_len(v_card)) < ((20LL)))) {
int32_t _vt37 = (int32_t)9;
vstr_free(&v_card);
vstr_free(&v_d1);
vstr_free(&v_branch);
vstr_free(&v_layout);
vstr_free(&v_graph);
return _vt37;
}
VStr _vt38 = vstr_from_bytes("cremona post_tab_core ok", 24);
vprint_str(_vt38);
vstr_free(&_vt38);
int32_t _vt39 = (int32_t)0;
vstr_free(&v_card);
vstr_free(&v_d1);
vstr_free(&v_branch);
vstr_free(&v_layout);
vstr_free(&v_graph);
return _vt39;
vstr_free(&v_card);
vstr_free(&v_d1);
vstr_free(&v_branch);
vstr_free(&v_layout);
vstr_free(&v_graph);
return 0;
}

static int32_t v_peek__policy___classify__peek__gesture_a4_fn(double v_dx__px, double v_dy__px, double v_dt__ms, double v_sheet__h__px) {
double _vt40;
if (((v_dt__ms) < (16.0))) {
_vt40 = 0.016;
} else {
_vt40 = ((v_dt__ms) / (1000.0));
}
double v_safe__dt = _vt40;
double v_vx = ((v_dx__px) / (v_safe__dt));
double v_vy = ((v_dy__px) / (v_safe__dt));
double _vt41;
if (((v_dx__px) < (0.0))) {
_vt41 = (-(v_dx__px));
} else {
_vt41 = v_dx__px;
}
double v_abs__dx = _vt41;
double _vt42;
if (((v_dy__px) < (0.0))) {
_vt42 = (-(v_dy__px));
} else {
_vt42 = v_dy__px;
}
double v_abs__dy = _vt42;
double _vt43;
if (((v_vx) < (0.0))) {
_vt43 = (-(v_vx));
} else {
_vt43 = v_vx;
}
double v_abs__vx = _vt43;
int _vt44 = 0;
if ((((v_abs__dx) > (((v_abs__dy) * (1.35))))) == 1) {
int _vt45 = 1;
if ((((v_abs__dx) > (140.0))) == 0) {
_vt45 = (((v_abs__vx) > (900.0)));
}
_vt44 = (_vt45);
}
if (_vt44) {
int32_t _vt46 = (int32_t)3;
return _vt46;
}
int _vt47 = 1;
if ((((v_dy__px) > (((v_sheet__h__px) * (0.28))))) == 0) {
_vt47 = (((v_vy) > (1100.0)));
}
if (_vt47) {
int32_t _vt48 = (int32_t)1;
return _vt48;
}
int _vt49 = 1;
if ((((v_dy__px) < ((-(120.0))))) == 0) {
_vt49 = (((v_vy) < ((-(1100.0)))));
}
if (_vt49) {
int32_t _vt50 = (int32_t)2;
return _vt50;
}
int32_t _vt51 = (int32_t)0;
return _vt51;
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int v_peek__policy___is__excluded__from__peek_a2_fn(VStr v_url, VStr v_host) {
VStr _vt52 = vstr_clone(v_url);
VStr _vt53 = vstr_from_bytes("/oauth", 6);
int _vt54 = 1;
if ((v_std_str___str__contains_a2_fn(_vt52, _vt53)) == 0) {
VStr _vt55 = vstr_clone(v_url);
VStr _vt56 = vstr_from_bytes("/authorize", 10);
_vt54 = (v_std_str___str__contains_a2_fn(_vt55, _vt56));
_vt55.s = NULL;
_vt56.s = NULL;
vstr_free(&_vt56);
vstr_free(&_vt55);
}
int _vt57 = 1;
if ((_vt54) == 0) {
VStr _vt58 = vstr_clone(v_url);
VStr _vt59 = vstr_from_bytes("/login", 6);
_vt57 = (v_std_str___str__contains_a2_fn(_vt58, _vt59));
_vt58.s = NULL;
_vt59.s = NULL;
vstr_free(&_vt59);
vstr_free(&_vt58);
}
int _vt60 = 1;
if ((_vt57) == 0) {
VStr _vt61 = vstr_clone(v_url);
VStr _vt62 = vstr_from_bytes("/signin", 7);
_vt60 = (v_std_str___str__contains_a2_fn(_vt61, _vt62));
_vt61.s = NULL;
_vt62.s = NULL;
vstr_free(&_vt62);
vstr_free(&_vt61);
}
int _vt63 = 1;
if ((_vt60) == 0) {
VStr _vt64 = vstr_clone(v_url);
VStr _vt65 = vstr_from_bytes("/checkout", 9);
_vt63 = (v_std_str___str__contains_a2_fn(_vt64, _vt65));
_vt64.s = NULL;
_vt65.s = NULL;
vstr_free(&_vt65);
vstr_free(&_vt64);
}
int _vt66 = 1;
if ((_vt63) == 0) {
VStr _vt67 = vstr_clone(v_host);
VStr _vt68 = vstr_from_bytes("accounts.google.", 16);
_vt66 = (v_std_str___str__contains_a2_fn(_vt67, _vt68));
_vt67.s = NULL;
_vt68.s = NULL;
vstr_free(&_vt68);
vstr_free(&_vt67);
}
int _vt69 = 1;
if ((_vt66) == 0) {
VStr _vt70 = vstr_clone(v_host);
VStr _vt71 = vstr_from_bytes("stripe.com", 10);
_vt69 = (v_std_str___str__contains_a2_fn(_vt70, _vt71));
_vt70.s = NULL;
_vt71.s = NULL;
vstr_free(&_vt71);
vstr_free(&_vt70);
}
int _vt72 = 1;
if ((_vt69) == 0) {
VStr _vt73 = vstr_from_bytes("paypal.com", 10);
_vt72 = (v_std_str___str__contains_a2_fn(v_host, _vt73));
_vt73.s = NULL;
v_host.s = NULL;
vstr_free(&_vt73);
}
if (_vt72) {
_vt52.s = NULL;
_vt53.s = NULL;
vstr_free(&_vt53);
vstr_free(&_vt52);
int _vt74 = 1;
vstr_free(&v_host);
vstr_free(&v_url);
return _vt74;
}
_vt52.s = NULL;
_vt53.s = NULL;
vstr_free(&_vt53);
vstr_free(&_vt52);
VStr _vt75 = vstr_clone(v_url);
VStr _vt76 = vstr_from_bytes(".apk", 4);
int _vt77 = 1;
if ((v_std_str___str__ends__with_a2_fn(_vt75, _vt76)) == 0) {
VStr _vt78 = vstr_clone(v_url);
VStr _vt79 = vstr_from_bytes(".pdf", 4);
_vt77 = (v_std_str___str__ends__with_a2_fn(_vt78, _vt79));
_vt78.s = NULL;
_vt79.s = NULL;
vstr_free(&_vt79);
vstr_free(&_vt78);
}
int _vt80 = 1;
if ((_vt77) == 0) {
VStr _vt81 = vstr_from_bytes(".zip", 4);
_vt80 = (v_std_str___str__ends__with_a2_fn(v_url, _vt81));
_vt81.s = NULL;
v_url.s = NULL;
vstr_free(&_vt81);
}
if (_vt80) {
_vt75.s = NULL;
_vt76.s = NULL;
vstr_free(&_vt76);
vstr_free(&_vt75);
int _vt82 = 1;
vstr_free(&v_host);
vstr_free(&v_url);
return _vt82;
}
_vt75.s = NULL;
_vt76.s = NULL;
vstr_free(&_vt76);
vstr_free(&_vt75);
int _vt83 = 0;
vstr_free(&v_host);
vstr_free(&v_url);
return _vt83;
vstr_free(&v_host);
vstr_free(&v_url);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int32_t v_peek__policy___classify__link__action_a4_fn(VStr v_source__host, VStr v_target__host, VStr v_target__url, int v_peek__external__only) {
VStr _vt84 = vstr_clone(v_target__host);
if (v_peek__policy___is__excluded__from__peek_a2_fn(v_target__url, _vt84)) {
_vt84.s = NULL;
v_target__url.s = NULL;
vstr_free(&_vt84);
int32_t _vt85 = (int32_t)2;
vstr_free(&v_target__url);
vstr_free(&v_target__host);
vstr_free(&v_source__host);
return _vt85;
}
_vt84.s = NULL;
v_target__url.s = NULL;
vstr_free(&_vt84);
if (vstr_eq(v_source__host, v_target__host)) {
int32_t _vt86;
if (v_peek__external__only) {
_vt86 = (int32_t)0;
} else {
_vt86 = (int32_t)1;
}
int32_t _vt87 = _vt86;
vstr_free(&v_target__url);
vstr_free(&v_target__host);
vstr_free(&v_source__host);
return _vt87;
}
int32_t _vt88 = (int32_t)1;
vstr_free(&v_target__url);
vstr_free(&v_target__host);
vstr_free(&v_source__host);
return _vt88;
vstr_free(&v_target__url);
vstr_free(&v_target__host);
vstr_free(&v_source__host);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int v_std_str___str__match__at_a3_fn(VStr v_h, int64_t v_at, VStr v_n) {
int64_t v_nl = vstr_len(v_n);
int64_t v_j = ((int64_t)((int32_t)0));
while (1) {
int _vt89 = ((v_j) < (v_nl));
if (!(_vt89)) break;
{
if (((vstr_byte_at(v_h, (int64_t)(((v_at) + (v_j))))) != (vstr_byte_at(v_n, (int64_t)(v_j))))) {
int _vt90 = 0;
vstr_free(&v_n);
vstr_free(&v_h);
return _vt90;
}
v_j = ((v_j) + ((1LL)));
}
}
int _vt91 = 1;
vstr_free(&v_n);
vstr_free(&v_h);
return _vt91;
vstr_free(&v_n);
vstr_free(&v_h);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int v_std_str___str__contains_a2_fn(VStr v_h, VStr v_n) {
int64_t v_hl = vstr_len(v_h);
int64_t v_nl = vstr_len(v_n);
if (((v_nl) == ((0LL)))) {
int _vt92 = 1;
vstr_free(&v_n);
vstr_free(&v_h);
return _vt92;
}
if (((v_nl) > (v_hl))) {
int _vt93 = 0;
vstr_free(&v_n);
vstr_free(&v_h);
return _vt93;
}
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt94 = ((((v_i) + (v_nl))) <= (v_hl));
if (!(_vt94)) break;
{
VStr _vt95 = vstr_clone(v_h);
VStr _vt96 = vstr_clone(v_n);
if (v_std_str___str__match__at_a3_fn(_vt95, v_i, _vt96)) {
_vt95.s = NULL;
_vt96.s = NULL;
vstr_free(&_vt96);
vstr_free(&_vt95);
int _vt97 = 1;
vstr_free(&v_n);
vstr_free(&v_h);
return _vt97;
}
_vt95.s = NULL;
_vt96.s = NULL;
vstr_free(&_vt96);
vstr_free(&_vt95);
v_i = ((v_i) + ((1LL)));
}
}
int _vt98 = 0;
vstr_free(&v_n);
vstr_free(&v_h);
return _vt98;
vstr_free(&v_n);
vstr_free(&v_h);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int v_std_str___str__starts__with_a2_fn(VStr v_h, VStr v_pre) {
if (((vstr_len(v_pre)) > (vstr_len(v_h)))) {
int _vt99 = 0;
vstr_free(&v_pre);
vstr_free(&v_h);
return _vt99;
}
int _vt100 = v_std_str___str__match__at_a3_fn(v_h, (0LL), v_pre);
v_pre.s = NULL;
v_h.s = NULL;
vstr_free(&v_pre);
vstr_free(&v_h);
return _vt100;
vstr_free(&v_pre);
vstr_free(&v_h);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int v_std_str___str__ends__with_a2_fn(VStr v_h, VStr v_suf) {
int64_t v_hl = vstr_len(v_h);
int64_t v_sl = vstr_len(v_suf);
if (((v_sl) > (v_hl))) {
int _vt101 = 0;
vstr_free(&v_suf);
vstr_free(&v_h);
return _vt101;
}
int _vt102 = v_std_str___str__match__at_a3_fn(v_h, ((v_hl) - (v_sl)), v_suf);
v_suf.s = NULL;
v_h.s = NULL;
vstr_free(&v_suf);
vstr_free(&v_h);
return _vt102;
vstr_free(&v_suf);
vstr_free(&v_h);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_std_str___str__replace_a3_fn(VStr v_h, VStr v_from, VStr v_to) {
int64_t v_fl = vstr_len(v_from);
int64_t v_hl = vstr_len(v_h);
if (((v_fl) == ((0LL)))) {
VStr _vt103 = vstr_clone(v_to);
VStr v_out = _vt103;
_vt103.s = NULL;
vstr_free(&_vt103);
int64_t v_k = ((int64_t)((int32_t)0));
while (1) {
int _vt104 = ((v_k) < (v_hl));
if (!(_vt104)) break;
{
VStr _vt105 = vstr_slice(v_h, (int64_t)(v_k), (int64_t)(((v_k) + (((int64_t)((int32_t)1))))));
VStr _vt106 = vstr_concat(v_out, _vt105);
VStr _vt107 = _vt106;
_vt106.s = NULL;
vstr_free(&_vt106);
vstr_free(&_vt105);
vstr_free(&v_out);
v_out = _vt107;
VStr _vt108 = vstr_clone(v_to);
VStr _vt109 = vstr_concat(v_out, _vt108);
VStr _vt110 = _vt109;
_vt109.s = NULL;
vstr_free(&_vt109);
vstr_free(&_vt108);
vstr_free(&v_out);
v_out = _vt110;
v_k = ((v_k) + ((1LL)));
}
}
VStr _vt111 = v_out;
v_out.s = NULL;
vstr_free(&v_out);
vstr_free(&v_to);
vstr_free(&v_from);
vstr_free(&v_h);
return _vt111;
vstr_free(&v_out);
}
VStr _vt112 = vstr_from_bytes("", 0);
VStr v_out = _vt112;
_vt112.s = NULL;
vstr_free(&_vt112);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt113 = ((v_i) < (v_hl));
if (!(_vt113)) break;
{
int _vt114 = 0;
if ((((((v_i) + (v_fl))) <= (v_hl))) == 1) {
VStr _vt115 = vstr_clone(v_h);
VStr _vt116 = vstr_clone(v_from);
_vt114 = (v_std_str___str__match__at_a3_fn(_vt115, v_i, _vt116));
_vt115.s = NULL;
_vt116.s = NULL;
vstr_free(&_vt116);
vstr_free(&_vt115);
}
if (_vt114) {
VStr _vt117 = vstr_clone(v_to);
VStr _vt118 = vstr_concat(v_out, _vt117);
VStr _vt119 = _vt118;
_vt118.s = NULL;
vstr_free(&_vt118);
vstr_free(&_vt117);
vstr_free(&v_out);
v_out = _vt119;
v_i = ((v_i) + (v_fl));
} else {
VStr _vt120 = vstr_slice(v_h, (int64_t)(v_i), (int64_t)(((v_i) + (((int64_t)((int32_t)1))))));
VStr _vt121 = vstr_concat(v_out, _vt120);
VStr _vt122 = _vt121;
_vt121.s = NULL;
vstr_free(&_vt121);
vstr_free(&_vt120);
vstr_free(&v_out);
v_out = _vt122;
v_i = ((v_i) + ((1LL)));
}
0;
}
}
VStr _vt123 = v_out;
v_out.s = NULL;
vstr_free(&v_out);
vstr_free(&v_to);
vstr_free(&v_from);
vstr_free(&v_h);
return _vt123;
vstr_free(&v_out);
vstr_free(&v_to);
vstr_free(&v_from);
vstr_free(&v_h);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_std_str___str__substring_a3_fn(VStr v_s, int64_t v_start, int64_t v_stop) {
VStr _vt124 = vstr_slice(v_s, (int64_t)(v_start), (int64_t)(v_stop));
VStr _vt125 = _vt124;
_vt124.s = NULL;
vstr_free(&_vt124);
vstr_free(&v_s);
return _vt125;
vstr_free(&v_s);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int64_t v_trail__graph___find__index_a2_fn(VVec_Int64 v_ids, int64_t v_target) {
int64_t v_i = (0LL);
int64_t v_n = vvec_Vec_Int64_len(&v_ids);
while (1) {
int _vt126 = ((v_i) < (v_n));
if (!(_vt126)) break;
{
int64_t _vt127 = (int64_t)(v_i);
if (_vt127 < 0 || _vt127 >= v_ids.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
if (((v_ids.data[_vt127]) == (v_target))) {
int64_t _vt128 = v_i;
v_drop_Vec_Int64(&v_ids);
return _vt128;
}
v_i += ((int64_t)((int32_t)1));
}
}
int64_t _vt129 = ((int64_t)((-((int32_t)1))));
v_drop_Vec_Int64(&v_ids);
return _vt129;
v_drop_Vec_Int64(&v_ids);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vtrail_graph__LayoutAcc v_trail__graph___dfs__layout_a9_fn(int64_t v_idx, int64_t v_depth, int64_t v_root__id, int v_hidden, VVec_Int64 v_ids, VVec_Int64 v_parents, VVec_Bool v_collapsed, VVec_Bool v_visited, VVec_String v_out__lines) {
VVec_Bool v_vis = v_visited;
v_visited.data = NULL;
v_visited.len = 0;
VVec_String v_out = v_out__lines;
v_out__lines.data = NULL;
v_out__lines.len = 0;
int _vt130 = 1;
if ((((v_idx) < ((0LL)))) == 0) {
_vt130 = (((v_idx) >= (vvec_Vec_Int64_len(&v_ids))));
}
int _vt131 = 1;
if ((_vt130) == 0) {
int64_t _vt132 = (int64_t)(v_idx);
if (_vt132 < 0 || _vt132 >= v_vis.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt131 = (v_vis.data[_vt132]);
}
if (_vt131) {
Vtrail_graph__LayoutAcc _vt133 = (Vtrail_graph__LayoutAcc){ .v_vis = v_vis, .v_out = v_out };
Vtrail_graph__LayoutAcc _vt134 = _vt133;
v_out.data = NULL;
v_out.len = 0;
v_vis.data = NULL;
v_vis.len = 0;
_vt133.v_vis.data = NULL;
_vt133.v_vis.len = 0;
_vt133.v_out.data = NULL;
_vt133.v_out.len = 0;
v_drop_trail_graph__LayoutAcc(&_vt133);
v_drop_Vec_String(&v_out);
v_drop_Vec_Bool(&v_vis);
v_drop_Vec_String(&v_out__lines);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Bool(&v_collapsed);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
return _vt134;
}
int64_t _vt135 = (int64_t)(v_idx);
if (_vt135 < 0 || _vt135 >= v_vis.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_vis.data[_vt135] = 1;
int64_t _vt136 = (int64_t)(v_idx);
if (_vt136 < 0 || _vt136 >= v_ids.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t v_id = v_ids.data[_vt136];
int64_t v_child__count = (0LL);
int64_t v_j = (0LL);
int64_t v_n = vvec_Vec_Int64_len(&v_ids);
while (1) {
int _vt137 = ((v_j) < (v_n));
if (!(_vt137)) break;
{
int64_t _vt138 = (int64_t)(v_j);
if (_vt138 < 0 || _vt138 >= v_parents.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
if (((v_parents.data[_vt138]) == (v_id))) {
v_child__count += ((int64_t)((int32_t)1));
}
v_j += ((int64_t)((int32_t)1));
}
}
int64_t _vt139;
if (((v_depth) > ((3LL)))) {
_vt139 = ((int64_t)((int32_t)3));
} else {
_vt139 = v_depth;
}
int64_t v_clamped__depth = _vt139;
int32_t _vt140;
if (v_hidden) {
_vt140 = (int32_t)1;
} else {
_vt140 = (int32_t)0;
}
int32_t v_hidden__flag = _vt140;
VStr _vt141 = vstr_from_bytes("", 0);
VStr _vt142 = vstr_from_i64(v_id);
VStr _vt143 = vstr_concat(_vt141, _vt142);
VStr _vt144 = vstr_from_bytes("|", 1);
VStr _vt145 = vstr_concat(_vt143, _vt144);
VStr _vt146 = vstr_from_i64(v_clamped__depth);
VStr _vt147 = vstr_concat(_vt145, _vt146);
VStr _vt148 = vstr_from_bytes("|", 1);
VStr _vt149 = vstr_concat(_vt147, _vt148);
VStr _vt150 = vstr_from_i64(v_root__id);
VStr _vt151 = vstr_concat(_vt149, _vt150);
VStr _vt152 = vstr_from_bytes("|", 1);
VStr _vt153 = vstr_concat(_vt151, _vt152);
VStr _vt154 = vstr_from_i64(v_child__count);
VStr _vt155 = vstr_concat(_vt153, _vt154);
VStr _vt156 = vstr_from_bytes("|", 1);
VStr _vt157 = vstr_concat(_vt155, _vt156);
VStr _vt158 = vstr_from_i32(v_hidden__flag);
VStr _vt159 = vstr_concat(_vt157, _vt158);
vvec_Vec_String_push(&v_out, _vt159);
_vt159.s = NULL;
vstr_free(&_vt159);
vstr_free(&_vt158);
vstr_free(&_vt157);
vstr_free(&_vt156);
vstr_free(&_vt155);
vstr_free(&_vt154);
vstr_free(&_vt153);
vstr_free(&_vt152);
vstr_free(&_vt151);
vstr_free(&_vt150);
vstr_free(&_vt149);
vstr_free(&_vt148);
vstr_free(&_vt147);
vstr_free(&_vt146);
vstr_free(&_vt145);
vstr_free(&_vt144);
vstr_free(&_vt143);
vstr_free(&_vt142);
vstr_free(&_vt141);
int _vt160 = 1;
if ((v_hidden) == 0) {
int64_t _vt161 = (int64_t)(v_idx);
if (_vt161 < 0 || _vt161 >= v_collapsed.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt160 = (v_collapsed.data[_vt161]);
}
int v_child__hidden = _vt160;
int64_t v_k = (0LL);
while (1) {
int _vt162 = ((v_k) < (v_n));
if (!(_vt162)) break;
{
int64_t _vt163 = (int64_t)(v_k);
if (_vt163 < 0 || _vt163 >= v_parents.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int _vt164 = 0;
if ((((v_parents.data[_vt163]) == (v_id))) == 1) {
int64_t _vt165 = (int64_t)(v_k);
if (_vt165 < 0 || _vt165 >= v_vis.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt164 = ((!(v_vis.data[_vt165])));
}
if (_vt164) {
VVec_Int64 _vt166 = v_clone_Vec_Int64(v_ids);
VVec_Int64 _vt167 = v_clone_Vec_Int64(v_parents);
VVec_Bool _vt168 = v_clone_Vec_Bool(v_collapsed);
Vtrail_graph__LayoutAcc _vt169 = v_trail__graph___dfs__layout_a9_fn(v_k, ((v_depth) + ((1LL))), v_root__id, v_child__hidden, _vt166, _vt167, _vt168, v_vis, v_out);
Vtrail_graph__LayoutAcc v_res = _vt169;
v_out.data = NULL;
v_out.len = 0;
_vt166.data = NULL;
_vt166.len = 0;
_vt167.data = NULL;
_vt167.len = 0;
_vt168.data = NULL;
_vt168.len = 0;
v_vis.data = NULL;
v_vis.len = 0;
_vt169.v_vis.data = NULL;
_vt169.v_vis.len = 0;
_vt169.v_out.data = NULL;
_vt169.v_out.len = 0;
v_drop_trail_graph__LayoutAcc(&_vt169);
v_drop_Vec_Bool(&_vt168);
v_drop_Vec_Int64(&_vt167);
v_drop_Vec_Int64(&_vt166);
VVec_Bool _vt170 = v_clone_Vec_Bool(v_res.v_vis);
VVec_Bool _vt171 = _vt170;
_vt170.data = NULL;
_vt170.len = 0;
v_drop_Vec_Bool(&_vt170);
v_drop_Vec_Bool(&v_vis);
v_vis = _vt171;
VVec_String _vt172 = v_res.v_out;
v_res.v_out.data = NULL;
v_res.v_out.len = 0;
v_drop_Vec_String(&v_out);
v_out = _vt172;
v_drop_trail_graph__LayoutAcc(&v_res);
}
v_k += ((int64_t)((int32_t)1));
}
}
Vtrail_graph__LayoutAcc _vt173 = (Vtrail_graph__LayoutAcc){ .v_vis = v_vis, .v_out = v_out };
Vtrail_graph__LayoutAcc _vt174 = _vt173;
v_out.data = NULL;
v_out.len = 0;
v_vis.data = NULL;
v_vis.len = 0;
_vt173.v_vis.data = NULL;
_vt173.v_vis.len = 0;
_vt173.v_out.data = NULL;
_vt173.v_out.len = 0;
v_drop_trail_graph__LayoutAcc(&_vt173);
v_drop_Vec_String(&v_out);
v_drop_Vec_Bool(&v_vis);
v_drop_Vec_String(&v_out__lines);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Bool(&v_collapsed);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
return _vt174;
v_drop_Vec_String(&v_out);
v_drop_Vec_Bool(&v_vis);
v_drop_Vec_String(&v_out__lines);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Bool(&v_collapsed);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_trail__graph___layout__trail__graph_a1_fn(VStr v_serialized) {
VStr _vt175 = vstr_from_bytes("\n", 1);
VVec_String _vt176 = vstr_split(v_serialized, _vt175);
VVec_String v_lines = _vt176;
_vt176.data = NULL;
_vt176.len = 0;
v_drop_Vec_String(&_vt176);
vstr_free(&_vt175);
VVec_Int64 _vt177 = (VVec_Int64){0};
VVec_Int64 v_ids = _vt177;
_vt177.data = NULL;
_vt177.len = 0;
v_drop_Vec_Int64(&_vt177);
VVec_Int64 _vt178 = (VVec_Int64){0};
VVec_Int64 v_parents = _vt178;
_vt178.data = NULL;
_vt178.len = 0;
v_drop_Vec_Int64(&_vt178);
VVec_Bool _vt179 = (VVec_Bool){0};
VVec_Bool v_collapsed = _vt179;
_vt179.data = NULL;
_vt179.len = 0;
v_drop_Vec_Bool(&_vt179);
VVec_Bool _vt180 = (VVec_Bool){0};
VVec_Bool v_visited = _vt180;
_vt180.data = NULL;
_vt180.len = 0;
v_drop_Vec_Bool(&_vt180);
VVec_String _vt181 = v_clone_Vec_String(v_lines);
{
int64_t _vt182 = 0;
int64_t _vt182_len = _vt181.len;
for (; _vt182 < _vt182_len; ++_vt182) {
VStr v_line = vstr_clone(_vt181.data[_vt182]);
if (((vstr_len(v_line)) > ((0LL)))) {
VStr _vt183 = vstr_from_bytes("|", 1);
VVec_String _vt184 = vstr_split(v_line, _vt183);
VVec_String v_parts = _vt184;
_vt184.data = NULL;
_vt184.len = 0;
v_drop_Vec_String(&_vt184);
vstr_free(&_vt183);
if (((vvec_Vec_String_len(&v_parts)) >= ((3LL)))) {
int64_t _vt185 = (int64_t)(((int64_t)((int32_t)0)));
if (_vt185 < 0 || _vt185 >= v_parts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt186 = vstr_clone(v_parts.data[_vt185]);
VOption_Int64 _vt187 = vstr_parse_int(_vt186);
int64_t _vt188 = (int64_t){0};
if ((_vt187.tag == 0)) {
int64_t v_v = _vt187.u.v0.v___0;
_vt188 = v_v;
goto _vt189;
}
if ((_vt187.tag == 1)) {
_vt188 = ((int64_t)((int32_t)0));
goto _vt189;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt189:;
int64_t v_id = _vt188;
vstr_free(&_vt186);
int64_t _vt190 = (int64_t)(((int64_t)((int32_t)1)));
if (_vt190 < 0 || _vt190 >= v_parts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt191 = vstr_clone(v_parts.data[_vt190]);
VOption_Int64 _vt192 = vstr_parse_int(_vt191);
int64_t _vt193 = (int64_t){0};
if ((_vt192.tag == 0)) {
int64_t v_v = _vt192.u.v0.v___0;
_vt193 = v_v;
goto _vt194;
}
if ((_vt192.tag == 1)) {
_vt193 = ((int64_t)((-((int32_t)1))));
goto _vt194;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt194:;
int64_t v_pid = _vt193;
vstr_free(&_vt191);
int64_t _vt195 = (int64_t)(((int64_t)((int32_t)2)));
if (_vt195 < 0 || _vt195 >= v_parts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt196 = vstr_clone(v_parts.data[_vt195]);
VOption_Int64 _vt197 = vstr_parse_int(_vt196);
int _vt198 = (int){0};
if ((_vt197.tag == 0)) {
int64_t v_v = _vt197.u.v0.v___0;
_vt198 = ((v_v) != ((0LL)));
goto _vt199;
}
if ((_vt197.tag == 1)) {
_vt198 = 0;
goto _vt199;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt199:;
int v_col = _vt198;
vstr_free(&_vt196);
vvec_Vec_Int64_push(&v_ids, v_id);
vvec_Vec_Int64_push(&v_parents, v_pid);
vvec_Vec_Bool_push(&v_collapsed, v_col);
vvec_Vec_Bool_push(&v_visited, 0);
}
v_drop_Vec_String(&v_parts);
}
vstr_free(&v_line);
}
}
VVec_String _vt200 = (VVec_String){0};
VVec_String v_out__lines = _vt200;
_vt200.data = NULL;
_vt200.len = 0;
v_drop_Vec_String(&_vt200);
int64_t v_n = vvec_Vec_Int64_len(&v_ids);
int64_t v_i = (0LL);
while (1) {
int _vt201 = ((v_i) < (v_n));
if (!(_vt201)) break;
{
int64_t _vt202 = (int64_t)(v_i);
if (_vt202 < 0 || _vt202 >= v_parents.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t v_p = v_parents.data[_vt202];
int _vt203 = 1;
if ((((v_p) < ((0LL)))) == 0) {
VVec_Int64 _vt204 = v_clone_Vec_Int64(v_ids);
_vt203 = (((v_trail__graph___find__index_a2_fn(_vt204, v_p)) < ((0LL))));
_vt204.data = NULL;
_vt204.len = 0;
v_drop_Vec_Int64(&_vt204);
}
if (_vt203) {
int64_t _vt205 = (int64_t)(v_i);
if (_vt205 < 0 || _vt205 >= v_ids.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_Int64 _vt206 = v_clone_Vec_Int64(v_ids);
VVec_Int64 _vt207 = v_clone_Vec_Int64(v_parents);
VVec_Bool _vt208 = v_clone_Vec_Bool(v_collapsed);
Vtrail_graph__LayoutAcc _vt209 = v_trail__graph___dfs__layout_a9_fn(v_i, (0LL), v_ids.data[_vt205], 0, _vt206, _vt207, _vt208, v_visited, v_out__lines);
Vtrail_graph__LayoutAcc v_res = _vt209;
v_out__lines.data = NULL;
v_out__lines.len = 0;
_vt206.data = NULL;
_vt206.len = 0;
_vt207.data = NULL;
_vt207.len = 0;
_vt208.data = NULL;
_vt208.len = 0;
v_visited.data = NULL;
v_visited.len = 0;
_vt209.v_vis.data = NULL;
_vt209.v_vis.len = 0;
_vt209.v_out.data = NULL;
_vt209.v_out.len = 0;
v_drop_trail_graph__LayoutAcc(&_vt209);
v_drop_Vec_Bool(&_vt208);
v_drop_Vec_Int64(&_vt207);
v_drop_Vec_Int64(&_vt206);
VVec_Bool _vt210 = v_clone_Vec_Bool(v_res.v_vis);
VVec_Bool _vt211 = _vt210;
_vt210.data = NULL;
_vt210.len = 0;
v_drop_Vec_Bool(&_vt210);
v_drop_Vec_Bool(&v_visited);
v_visited = _vt211;
VVec_String _vt212 = v_res.v_out;
v_res.v_out.data = NULL;
v_res.v_out.len = 0;
v_drop_Vec_String(&v_out__lines);
v_out__lines = _vt212;
v_drop_trail_graph__LayoutAcc(&v_res);
}
v_i += ((int64_t)((int32_t)1));
}
}
v_i = (0LL);
while (1) {
int _vt213 = ((v_i) < (v_n));
if (!(_vt213)) break;
{
int64_t _vt214 = (int64_t)(v_i);
if (_vt214 < 0 || _vt214 >= v_visited.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
if ((!(v_visited.data[_vt214]))) {
int64_t _vt215 = (int64_t)(v_i);
if (_vt215 < 0 || _vt215 >= v_ids.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_Int64 _vt216 = v_clone_Vec_Int64(v_ids);
VVec_Int64 _vt217 = v_clone_Vec_Int64(v_parents);
VVec_Bool _vt218 = v_clone_Vec_Bool(v_collapsed);
Vtrail_graph__LayoutAcc _vt219 = v_trail__graph___dfs__layout_a9_fn(v_i, (0LL), v_ids.data[_vt215], 0, _vt216, _vt217, _vt218, v_visited, v_out__lines);
Vtrail_graph__LayoutAcc v_res = _vt219;
v_out__lines.data = NULL;
v_out__lines.len = 0;
_vt216.data = NULL;
_vt216.len = 0;
_vt217.data = NULL;
_vt217.len = 0;
_vt218.data = NULL;
_vt218.len = 0;
v_visited.data = NULL;
v_visited.len = 0;
_vt219.v_vis.data = NULL;
_vt219.v_vis.len = 0;
_vt219.v_out.data = NULL;
_vt219.v_out.len = 0;
v_drop_trail_graph__LayoutAcc(&_vt219);
v_drop_Vec_Bool(&_vt218);
v_drop_Vec_Int64(&_vt217);
v_drop_Vec_Int64(&_vt216);
VVec_Bool _vt220 = v_clone_Vec_Bool(v_res.v_vis);
VVec_Bool _vt221 = _vt220;
_vt220.data = NULL;
_vt220.len = 0;
v_drop_Vec_Bool(&_vt220);
v_drop_Vec_Bool(&v_visited);
v_visited = _vt221;
VVec_String _vt222 = v_res.v_out;
v_res.v_out.data = NULL;
v_res.v_out.len = 0;
v_drop_Vec_String(&v_out__lines);
v_out__lines = _vt222;
v_drop_trail_graph__LayoutAcc(&v_res);
}
v_i += ((int64_t)((int32_t)1));
}
}
VStr _vt223 = vstr_from_bytes("", 0);
VStr v_joined = _vt223;
_vt223.s = NULL;
vstr_free(&_vt223);
int64_t v_idx = (0LL);
while (1) {
int _vt224 = ((v_idx) < (vvec_Vec_String_len(&v_out__lines)));
if (!(_vt224)) break;
{
if (((v_idx) > ((0LL)))) {
VStr _vt225 = vstr_from_bytes("", 0);
VStr _vt226 = vstr_clone(v_joined);
VStr _vt227 = vstr_concat(_vt225, _vt226);
VStr _vt228 = vstr_from_bytes("\n", 1);
VStr _vt229 = vstr_concat(_vt227, _vt228);
VStr _vt230 = _vt229;
_vt229.s = NULL;
vstr_free(&_vt229);
vstr_free(&_vt228);
vstr_free(&_vt227);
vstr_free(&_vt226);
vstr_free(&_vt225);
vstr_free(&v_joined);
v_joined = _vt230;
}
VStr _vt231 = vstr_from_bytes("", 0);
VStr _vt232 = vstr_clone(v_joined);
VStr _vt233 = vstr_concat(_vt231, _vt232);
int64_t _vt234 = (int64_t)(v_idx);
if (_vt234 < 0 || _vt234 >= v_out__lines.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt235 = vstr_clone(vstr_clone(v_out__lines.data[_vt234]));
VStr _vt236 = vstr_concat(_vt233, _vt235);
VStr _vt237 = _vt236;
_vt236.s = NULL;
vstr_free(&_vt236);
vstr_free(&_vt235);
vstr_free(&_vt233);
vstr_free(&_vt232);
vstr_free(&_vt231);
vstr_free(&v_joined);
v_joined = _vt237;
v_idx += ((int64_t)((int32_t)1));
}
}
VStr _vt238 = v_joined;
v_joined.s = NULL;
vstr_free(&v_joined);
v_drop_Vec_String(&v_out__lines);
v_drop_Vec_String(&_vt181);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Bool(&v_collapsed);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
v_drop_Vec_String(&v_lines);
vstr_free(&v_serialized);
return _vt238;
vstr_free(&v_joined);
v_drop_Vec_String(&v_out__lines);
v_drop_Vec_String(&_vt181);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Bool(&v_collapsed);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
v_drop_Vec_String(&v_lines);
vstr_free(&v_serialized);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vtrail_graph__BranchAcc v_trail__graph___dfs__branch_a5_fn(int64_t v_idx, VVec_Int64 v_ids, VVec_Int64 v_parents, VVec_Bool v_visited, VVec_Int64 v_out__ids) {
VVec_Bool v_vis = v_visited;
v_visited.data = NULL;
v_visited.len = 0;
VVec_Int64 v_out = v_out__ids;
v_out__ids.data = NULL;
v_out__ids.len = 0;
int _vt239 = 1;
if ((((v_idx) < ((0LL)))) == 0) {
_vt239 = (((v_idx) >= (vvec_Vec_Int64_len(&v_ids))));
}
int _vt240 = 1;
if ((_vt239) == 0) {
int64_t _vt241 = (int64_t)(v_idx);
if (_vt241 < 0 || _vt241 >= v_vis.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt240 = (v_vis.data[_vt241]);
}
if (_vt240) {
Vtrail_graph__BranchAcc _vt242 = (Vtrail_graph__BranchAcc){ .v_vis = v_vis, .v_out = v_out };
Vtrail_graph__BranchAcc _vt243 = _vt242;
v_out.data = NULL;
v_out.len = 0;
v_vis.data = NULL;
v_vis.len = 0;
_vt242.v_vis.data = NULL;
_vt242.v_vis.len = 0;
_vt242.v_out.data = NULL;
_vt242.v_out.len = 0;
v_drop_trail_graph__BranchAcc(&_vt242);
v_drop_Vec_Int64(&v_out);
v_drop_Vec_Bool(&v_vis);
v_drop_Vec_Int64(&v_out__ids);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
return _vt243;
}
int64_t _vt244 = (int64_t)(v_idx);
if (_vt244 < 0 || _vt244 >= v_vis.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_vis.data[_vt244] = 1;
int64_t _vt245 = (int64_t)(v_idx);
if (_vt245 < 0 || _vt245 >= v_ids.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t v_id = v_ids.data[_vt245];
vvec_Vec_Int64_push(&v_out, v_id);
int64_t v_k = (0LL);
int64_t v_n = vvec_Vec_Int64_len(&v_ids);
while (1) {
int _vt246 = ((v_k) < (v_n));
if (!(_vt246)) break;
{
int64_t _vt247 = (int64_t)(v_k);
if (_vt247 < 0 || _vt247 >= v_parents.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int _vt248 = 0;
if ((((v_parents.data[_vt247]) == (v_id))) == 1) {
int64_t _vt249 = (int64_t)(v_k);
if (_vt249 < 0 || _vt249 >= v_vis.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt248 = ((!(v_vis.data[_vt249])));
}
if (_vt248) {
VVec_Int64 _vt250 = v_clone_Vec_Int64(v_ids);
VVec_Int64 _vt251 = v_clone_Vec_Int64(v_parents);
Vtrail_graph__BranchAcc _vt252 = v_trail__graph___dfs__branch_a5_fn(v_k, _vt250, _vt251, v_vis, v_out);
Vtrail_graph__BranchAcc v_res = _vt252;
v_out.data = NULL;
v_out.len = 0;
_vt250.data = NULL;
_vt250.len = 0;
_vt251.data = NULL;
_vt251.len = 0;
v_vis.data = NULL;
v_vis.len = 0;
_vt252.v_vis.data = NULL;
_vt252.v_vis.len = 0;
_vt252.v_out.data = NULL;
_vt252.v_out.len = 0;
v_drop_trail_graph__BranchAcc(&_vt252);
v_drop_Vec_Int64(&_vt251);
v_drop_Vec_Int64(&_vt250);
VVec_Bool _vt253 = v_clone_Vec_Bool(v_res.v_vis);
VVec_Bool _vt254 = _vt253;
_vt253.data = NULL;
_vt253.len = 0;
v_drop_Vec_Bool(&_vt253);
v_drop_Vec_Bool(&v_vis);
v_vis = _vt254;
VVec_Int64 _vt255 = v_res.v_out;
v_res.v_out.data = NULL;
v_res.v_out.len = 0;
v_drop_Vec_Int64(&v_out);
v_out = _vt255;
v_drop_trail_graph__BranchAcc(&v_res);
}
v_k += ((int64_t)((int32_t)1));
}
}
Vtrail_graph__BranchAcc _vt256 = (Vtrail_graph__BranchAcc){ .v_vis = v_vis, .v_out = v_out };
Vtrail_graph__BranchAcc _vt257 = _vt256;
v_out.data = NULL;
v_out.len = 0;
v_vis.data = NULL;
v_vis.len = 0;
_vt256.v_vis.data = NULL;
_vt256.v_vis.len = 0;
_vt256.v_out.data = NULL;
_vt256.v_out.len = 0;
v_drop_trail_graph__BranchAcc(&_vt256);
v_drop_Vec_Int64(&v_out);
v_drop_Vec_Bool(&v_vis);
v_drop_Vec_Int64(&v_out__ids);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
return _vt257;
v_drop_Vec_Int64(&v_out);
v_drop_Vec_Bool(&v_vis);
v_drop_Vec_Int64(&v_out__ids);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_trail__graph___collect__branch__ids_a2_fn(VStr v_serialized, int64_t v_root__tab__id) {
VStr _vt258 = vstr_from_bytes("\n", 1);
VVec_String _vt259 = vstr_split(v_serialized, _vt258);
VVec_String v_lines = _vt259;
_vt259.data = NULL;
_vt259.len = 0;
v_drop_Vec_String(&_vt259);
vstr_free(&_vt258);
VVec_Int64 _vt260 = (VVec_Int64){0};
VVec_Int64 v_ids = _vt260;
_vt260.data = NULL;
_vt260.len = 0;
v_drop_Vec_Int64(&_vt260);
VVec_Int64 _vt261 = (VVec_Int64){0};
VVec_Int64 v_parents = _vt261;
_vt261.data = NULL;
_vt261.len = 0;
v_drop_Vec_Int64(&_vt261);
VVec_Bool _vt262 = (VVec_Bool){0};
VVec_Bool v_visited = _vt262;
_vt262.data = NULL;
_vt262.len = 0;
v_drop_Vec_Bool(&_vt262);
VVec_String _vt263 = v_clone_Vec_String(v_lines);
{
int64_t _vt264 = 0;
int64_t _vt264_len = _vt263.len;
for (; _vt264 < _vt264_len; ++_vt264) {
VStr v_line = vstr_clone(_vt263.data[_vt264]);
if (((vstr_len(v_line)) > ((0LL)))) {
VStr _vt265 = vstr_from_bytes("|", 1);
VVec_String _vt266 = vstr_split(v_line, _vt265);
VVec_String v_parts = _vt266;
_vt266.data = NULL;
_vt266.len = 0;
v_drop_Vec_String(&_vt266);
vstr_free(&_vt265);
if (((vvec_Vec_String_len(&v_parts)) >= ((2LL)))) {
int64_t _vt267 = (int64_t)(((int64_t)((int32_t)0)));
if (_vt267 < 0 || _vt267 >= v_parts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt268 = vstr_clone(v_parts.data[_vt267]);
VOption_Int64 _vt269 = vstr_parse_int(_vt268);
int64_t _vt270 = (int64_t){0};
if ((_vt269.tag == 0)) {
int64_t v_v = _vt269.u.v0.v___0;
_vt270 = v_v;
goto _vt271;
}
if ((_vt269.tag == 1)) {
_vt270 = ((int64_t)((int32_t)0));
goto _vt271;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt271:;
int64_t v_id = _vt270;
vstr_free(&_vt268);
int64_t _vt272 = (int64_t)(((int64_t)((int32_t)1)));
if (_vt272 < 0 || _vt272 >= v_parts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt273 = vstr_clone(v_parts.data[_vt272]);
VOption_Int64 _vt274 = vstr_parse_int(_vt273);
int64_t _vt275 = (int64_t){0};
if ((_vt274.tag == 0)) {
int64_t v_v = _vt274.u.v0.v___0;
_vt275 = v_v;
goto _vt276;
}
if ((_vt274.tag == 1)) {
_vt275 = ((int64_t)((-((int32_t)1))));
goto _vt276;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt276:;
int64_t v_pid = _vt275;
vstr_free(&_vt273);
vvec_Vec_Int64_push(&v_ids, v_id);
vvec_Vec_Int64_push(&v_parents, v_pid);
vvec_Vec_Bool_push(&v_visited, 0);
}
v_drop_Vec_String(&v_parts);
}
vstr_free(&v_line);
}
}
VVec_Int64 _vt277 = v_clone_Vec_Int64(v_ids);
int64_t v_root__idx = v_trail__graph___find__index_a2_fn(_vt277, v_root__tab__id);
_vt277.data = NULL;
_vt277.len = 0;
v_drop_Vec_Int64(&_vt277);
if (((v_root__idx) < ((0LL)))) {
VStr _vt278 = vstr_from_bytes("", 0);
VStr _vt279 = vstr_from_i64(v_root__tab__id);
VStr _vt280 = vstr_concat(_vt278, _vt279);
VStr _vt281 = _vt280;
_vt280.s = NULL;
vstr_free(&_vt280);
vstr_free(&_vt279);
vstr_free(&_vt278);
v_drop_Vec_String(&_vt263);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
v_drop_Vec_String(&v_lines);
vstr_free(&v_serialized);
return _vt281;
}
VVec_Int64 _vt282 = (VVec_Int64){0};
Vtrail_graph__BranchAcc _vt283 = v_trail__graph___dfs__branch_a5_fn(v_root__idx, v_ids, v_parents, v_visited, _vt282);
Vtrail_graph__BranchAcc v_res = _vt283;
_vt282.data = NULL;
_vt282.len = 0;
v_ids.data = NULL;
v_ids.len = 0;
v_parents.data = NULL;
v_parents.len = 0;
v_visited.data = NULL;
v_visited.len = 0;
_vt283.v_vis.data = NULL;
_vt283.v_vis.len = 0;
_vt283.v_out.data = NULL;
_vt283.v_out.len = 0;
v_drop_trail_graph__BranchAcc(&_vt283);
v_drop_Vec_Int64(&_vt282);
VVec_Int64 v_out__ids = v_res.v_out;
v_res.v_out.data = NULL;
v_res.v_out.len = 0;
VStr _vt284 = vstr_from_bytes("", 0);
VStr v_joined = _vt284;
_vt284.s = NULL;
vstr_free(&_vt284);
int64_t v_idx = (0LL);
while (1) {
int _vt285 = ((v_idx) < (vvec_Vec_Int64_len(&v_out__ids)));
if (!(_vt285)) break;
{
if (((v_idx) > ((0LL)))) {
VStr _vt286 = vstr_from_bytes("", 0);
VStr _vt287 = vstr_clone(v_joined);
VStr _vt288 = vstr_concat(_vt286, _vt287);
VStr _vt289 = vstr_from_bytes(",", 1);
VStr _vt290 = vstr_concat(_vt288, _vt289);
VStr _vt291 = _vt290;
_vt290.s = NULL;
vstr_free(&_vt290);
vstr_free(&_vt289);
vstr_free(&_vt288);
vstr_free(&_vt287);
vstr_free(&_vt286);
vstr_free(&v_joined);
v_joined = _vt291;
}
VStr _vt292 = vstr_from_bytes("", 0);
VStr _vt293 = vstr_clone(v_joined);
VStr _vt294 = vstr_concat(_vt292, _vt293);
int64_t _vt295 = (int64_t)(v_idx);
if (_vt295 < 0 || _vt295 >= v_out__ids.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt296 = vstr_from_i64(v_out__ids.data[_vt295]);
VStr _vt297 = vstr_concat(_vt294, _vt296);
VStr _vt298 = _vt297;
_vt297.s = NULL;
vstr_free(&_vt297);
vstr_free(&_vt296);
vstr_free(&_vt294);
vstr_free(&_vt293);
vstr_free(&_vt292);
vstr_free(&v_joined);
v_joined = _vt298;
v_idx += ((int64_t)((int32_t)1));
}
}
VStr _vt299 = v_joined;
v_joined.s = NULL;
vstr_free(&v_joined);
v_drop_Vec_Int64(&v_out__ids);
v_drop_trail_graph__BranchAcc(&v_res);
v_drop_Vec_String(&_vt263);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
v_drop_Vec_String(&v_lines);
vstr_free(&v_serialized);
return _vt299;
vstr_free(&v_joined);
v_drop_Vec_Int64(&v_out__ids);
v_drop_trail_graph__BranchAcc(&v_res);
v_drop_Vec_String(&_vt263);
v_drop_Vec_Bool(&v_visited);
v_drop_Vec_Int64(&v_parents);
v_drop_Vec_Int64(&v_ids);
v_drop_Vec_String(&v_lines);
vstr_free(&v_serialized);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_watchpin__diff___normalize__watchpin__text_a1_fn(VStr v_raw) {
int64_t v_n = vstr_len(v_raw);
VStr _vt300 = vstr_from_bytes("", 0);
VStr v_out = _vt300;
_vt300.s = NULL;
vstr_free(&_vt300);
int v_in__ws = 1;
int64_t v_i = (0LL);
while (1) {
int _vt301 = ((v_i) < (v_n));
if (!(_vt301)) break;
{
int64_t v_b = vstr_byte_at(v_raw, (int64_t)(v_i));
int _vt302 = 1;
if ((((v_b) == (32LL))) == 0) {
_vt302 = (((v_b) == (9LL)));
}
int _vt303 = 1;
if ((_vt302) == 0) {
_vt303 = (((v_b) == (10LL)));
}
int _vt304 = 1;
if ((_vt303) == 0) {
_vt304 = (((v_b) == (13LL)));
}
int v_is__ws = _vt304;
if (v_is__ws) {
if ((!(v_in__ws))) {
VStr _vt305 = vstr_from_bytes("", 0);
VStr _vt306 = vstr_clone(v_out);
VStr _vt307 = vstr_concat(_vt305, _vt306);
VStr _vt308 = vstr_from_bytes(" ", 1);
VStr _vt309 = vstr_concat(_vt307, _vt308);
VStr _vt310 = _vt309;
_vt309.s = NULL;
vstr_free(&_vt309);
vstr_free(&_vt308);
vstr_free(&_vt307);
vstr_free(&_vt306);
vstr_free(&_vt305);
vstr_free(&v_out);
v_out = _vt310;
v_in__ws = 1;
}
} else {
VStr _vt311 = vstr_from_bytes("", 0);
VStr _vt312 = vstr_clone(v_out);
VStr _vt313 = vstr_concat(_vt311, _vt312);
VStr _vt314 = vstr_clone(vstr_slice(v_raw, (int64_t)(v_i), (int64_t)(((v_i) + (((int64_t)((int32_t)1)))))));
VStr _vt315 = vstr_concat(_vt313, _vt314);
VStr _vt316 = _vt315;
_vt315.s = NULL;
vstr_free(&_vt315);
vstr_free(&_vt314);
vstr_free(&_vt313);
vstr_free(&_vt312);
vstr_free(&_vt311);
vstr_free(&v_out);
v_out = _vt316;
v_in__ws = 0;
}
v_i += ((int64_t)((int32_t)1));
}
}
VStr _vt317 = vstr_trim(v_out);
VStr _vt318 = _vt317;
_vt317.s = NULL;
vstr_free(&_vt317);
vstr_free(&v_out);
vstr_free(&v_raw);
return _vt318;
vstr_free(&v_out);
vstr_free(&v_raw);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_watchpin__diff___fnv1a__hash__str_a1_fn(VStr v_text) {
VStr _vt319 = vstr_from_bytes("watchpin", 8);
Vstd_provenance__Provenance _vt320 = v_std_provenance___provenance__of__text_a2_fn(_vt319, v_text);
Vstd_provenance__Provenance v_p = _vt320;
v_text.s = NULL;
_vt319.s = NULL;
_vt320.v_source.s = NULL;
_vt320.v_ops.data = NULL;
_vt320.v_ops.len = 0;
v_drop_std_provenance__Provenance(&_vt320);
vstr_free(&_vt319);
VStr _vt321 = vstr_from_bytes("", 0);
VStr _vt322 = vstr_from_i64(v_p.v_hash);
VStr _vt323 = vstr_concat(_vt321, _vt322);
VStr _vt324 = _vt323;
_vt323.s = NULL;
vstr_free(&_vt323);
vstr_free(&_vt322);
vstr_free(&_vt321);
v_drop_std_provenance__Provenance(&v_p);
vstr_free(&v_text);
return _vt324;
v_drop_std_provenance__Provenance(&v_p);
vstr_free(&v_text);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static double v_watchpin__diff___extract__first__number_a1_fn(VStr v_text) {
int64_t v_n = vstr_len(v_text);
int64_t v_i = (0LL);
while (1) {
int _vt325 = ((v_i) < (v_n));
if (!(_vt325)) break;
{
int64_t v_b = vstr_byte_at(v_text, (int64_t)(v_i));
int _vt326 = 0;
if ((((v_b) >= (48LL))) == 1) {
_vt326 = (((v_b) <= (57LL)));
}
if (_vt326) {
double v_int__part = 0.0;
double v_frac__part = 0.0;
double v_frac__div = 1.0;
int v_seen__dot = 0;
while (1) {
int _vt327 = ((v_i) < (v_n));
if (!(_vt327)) break;
{
int64_t v_c = vstr_byte_at(v_text, (int64_t)(v_i));
int _vt328 = 0;
if ((((v_c) >= (48LL))) == 1) {
_vt328 = (((v_c) <= (57LL)));
}
if (_vt328) {
double v_d = ((double)(((v_c) - ((int32_t)48))));
if (v_seen__dot) {
v_frac__div *= 10.0;
v_frac__part += ((v_d) / (v_frac__div));
} else {
v_int__part = ((((v_int__part) * (10.0))) + (v_d));
}
0;
} else {
int _vt329 = 0;
if ((((v_c) == (46LL))) == 1) {
_vt329 = ((!(v_seen__dot)));
}
if (_vt329) {
v_seen__dot = 1;
} else {
if (((v_c) == (44LL))) {
} else {
break;
}
0;
}
0;
}
v_i += ((int64_t)((int32_t)1));
}
}
double _vt330 = ((v_int__part) + (v_frac__part));
vstr_free(&v_text);
return _vt330;
}
v_i += ((int64_t)((int32_t)1));
}
}
double _vt331 = (-(1.0));
vstr_free(&v_text);
return _vt331;
vstr_free(&v_text);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_watchpin__diff___evaluate__watchpin__diff_a3_fn(VStr v_prev__text, VStr v_prev__hash, VStr v_next__text) {
VStr _vt332 = v_watchpin__diff___normalize__watchpin__text_a1_fn(v_prev__text);
VStr v_norm__prev = _vt332;
v_prev__text.s = NULL;
_vt332.s = NULL;
vstr_free(&_vt332);
VStr _vt333 = v_watchpin__diff___normalize__watchpin__text_a1_fn(v_next__text);
VStr v_norm__next = _vt333;
v_next__text.s = NULL;
_vt333.s = NULL;
vstr_free(&_vt333);
VStr _vt334 = vstr_clone(v_norm__next);
VStr _vt335 = v_watchpin__diff___fnv1a__hash__str_a1_fn(_vt334);
VStr v_next__hash = _vt335;
_vt334.s = NULL;
_vt335.s = NULL;
vstr_free(&_vt335);
vstr_free(&_vt334);
int _vt336 = 0;
if ((vstr_eq(v_next__hash, v_prev__hash)) == 1) {
_vt336 = (vstr_eq(v_norm__prev, v_norm__next));
}
if (_vt336) {
VStr _vt337 = vstr_from_bytes("UNCHANGED|", 10);
VStr _vt338 = vstr_clone(v_next__hash);
VStr _vt339 = vstr_concat(_vt337, _vt338);
VStr _vt340 = vstr_from_bytes("|", 1);
VStr _vt341 = vstr_concat(_vt339, _vt340);
VStr _vt342 = _vt341;
_vt341.s = NULL;
vstr_free(&_vt341);
vstr_free(&_vt340);
vstr_free(&_vt339);
vstr_free(&_vt338);
vstr_free(&_vt337);
vstr_free(&v_next__hash);
vstr_free(&v_norm__next);
vstr_free(&v_norm__prev);
vstr_free(&v_next__text);
vstr_free(&v_prev__hash);
vstr_free(&v_prev__text);
return _vt342;
}
double v_a = v_watchpin__diff___extract__first__number_a1_fn(v_norm__prev);
v_norm__prev.s = NULL;
double v_b = v_watchpin__diff___extract__first__number_a1_fn(v_norm__next);
v_norm__next.s = NULL;
int _vt343 = 0;
if ((((v_a) > (0.0001))) == 1) {
_vt343 = (((v_b) >= (0.0)));
}
VStr _vt344 = (VStr){0};
if (_vt343) {
double v_pct = ((((((v_b) - (v_a))) / (v_a))) * (100.0));
double v_rounded = ((((double)((v_f2i64(((v_pct) * (10.0))))))) / (10.0));
VStr _vt345 = (VStr){0};
if (((v_rounded) > (0.0))) {
VStr _vt346 = vstr_from_bytes("+", 1);
_vt345 = _vt346;
_vt346.s = NULL;
vstr_free(&_vt346);
} else {
VStr _vt347 = vstr_from_bytes("", 0);
_vt345 = _vt347;
_vt347.s = NULL;
vstr_free(&_vt347);
}
VStr v_sign = _vt345;
_vt345.s = NULL;
vstr_free(&_vt345);
VStr _vt348 = vstr_from_bytes("", 0);
VStr _vt349 = vstr_clone(v_sign);
VStr _vt350 = vstr_concat(_vt348, _vt349);
VStr _vt351 = vstr_from_f64(v_rounded);
VStr _vt352 = vstr_concat(_vt350, _vt351);
VStr _vt353 = vstr_from_bytes("% (", 3);
VStr _vt354 = vstr_concat(_vt352, _vt353);
VStr _vt355 = vstr_from_f64(v_a);
VStr _vt356 = vstr_concat(_vt354, _vt355);
VStr _vt357 = vstr_from_bytes(" -> ", 4);
VStr _vt358 = vstr_concat(_vt356, _vt357);
VStr _vt359 = vstr_from_f64(v_b);
VStr _vt360 = vstr_concat(_vt358, _vt359);
VStr _vt361 = vstr_from_bytes(")", 1);
VStr _vt362 = vstr_concat(_vt360, _vt361);
_vt344 = _vt362;
_vt362.s = NULL;
vstr_free(&_vt362);
vstr_free(&_vt361);
vstr_free(&_vt360);
vstr_free(&_vt359);
vstr_free(&_vt358);
vstr_free(&_vt357);
vstr_free(&_vt356);
vstr_free(&_vt355);
vstr_free(&_vt354);
vstr_free(&_vt353);
vstr_free(&_vt352);
vstr_free(&_vt351);
vstr_free(&_vt350);
vstr_free(&_vt349);
vstr_free(&_vt348);
vstr_free(&v_sign);
} else {
VStr _vt363 = vstr_from_bytes("Updated", 7);
_vt344 = _vt363;
_vt363.s = NULL;
vstr_free(&_vt363);
}
VStr v_summary = _vt344;
_vt344.s = NULL;
vstr_free(&_vt344);
VStr _vt364 = vstr_from_bytes("CHANGED|", 8);
VStr _vt365 = vstr_clone(v_next__hash);
VStr _vt366 = vstr_concat(_vt364, _vt365);
VStr _vt367 = vstr_from_bytes("|", 1);
VStr _vt368 = vstr_concat(_vt366, _vt367);
VStr _vt369 = vstr_clone(v_summary);
VStr _vt370 = vstr_concat(_vt368, _vt369);
VStr _vt371 = _vt370;
_vt370.s = NULL;
vstr_free(&_vt370);
vstr_free(&_vt369);
vstr_free(&_vt368);
vstr_free(&_vt367);
vstr_free(&_vt366);
vstr_free(&_vt365);
vstr_free(&_vt364);
vstr_free(&v_summary);
vstr_free(&v_next__hash);
vstr_free(&v_norm__next);
vstr_free(&v_norm__prev);
vstr_free(&v_next__text);
vstr_free(&v_prev__hash);
vstr_free(&v_prev__text);
return _vt371;
vstr_free(&v_summary);
vstr_free(&v_next__hash);
vstr_free(&v_norm__next);
vstr_free(&v_norm__prev);
vstr_free(&v_next__text);
vstr_free(&v_prev__hash);
vstr_free(&v_prev__text);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_provenance__Provenance v_std_provenance___provenance__of__text_a2_fn(VStr v_source, VStr v_content) {
VVec_String _vt372 = (VVec_String){0};
VVec_String v_ops = _vt372;
_vt372.data = NULL;
_vt372.len = 0;
v_drop_Vec_String(&_vt372);
Vstd_provenance__Provenance _vt373 = (Vstd_provenance__Provenance){ .v_source = v_source, .v_hash = v_hash_str(v_content), .v_ops = v_ops };
Vstd_provenance__Provenance _vt374 = _vt373;
v_ops.data = NULL;
v_ops.len = 0;
v_source.s = NULL;
_vt373.v_source.s = NULL;
_vt373.v_ops.data = NULL;
_vt373.v_ops.len = 0;
v_drop_std_provenance__Provenance(&_vt373);
v_drop_Vec_String(&v_ops);
vstr_free(&v_content);
vstr_free(&v_source);
return _vt374;
v_drop_Vec_String(&v_ops);
vstr_free(&v_content);
vstr_free(&v_source);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VResult_std_provenance__Provenance_String v_std_provenance___provenance__of__file_a1_fn(VStr v_path) {
VStr _vt375 = vstr_clone(v_path);
VResult_String_String _vt376 = v_read_file_wrap(_vt375);
VStr _vt377 = (VStr){0};
if (_vt376.tag == 1) {
VStr _vt378 = _vt376.u.v1.v___0;
_vt376.u.v1.v___0.s = NULL;
vstr_free(&_vt377);
v_drop_Result_String_String(&_vt376);
vstr_free(&_vt375);
vstr_free(&v_path);
return (VResult_std_provenance__Provenance_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt378 } } };
}
_vt377 = _vt376.u.v0.v___0;
_vt376.u.v1.v___0.s = NULL;
_vt376.u.v0.v___0.s = NULL;
VStr v_text = _vt377;
_vt377.s = NULL;
vstr_free(&_vt377);
v_drop_Result_String_String(&_vt376);
vstr_free(&_vt375);
Vstd_provenance__Provenance _vt379 = v_std_provenance___provenance__of__text_a2_fn(v_path, v_text);
VResult_std_provenance__Provenance_String _vt380 = (VResult_std_provenance__Provenance_String){ .tag = 0, .u = { .v0 = { .v___0 = _vt379 } } };
VResult_std_provenance__Provenance_String _vt381 = _vt380;
v_text.s = NULL;
v_path.s = NULL;
_vt379.v_source.s = NULL;
_vt379.v_ops.data = NULL;
_vt379.v_ops.len = 0;
switch (_vt380.tag) {
case 0: _vt380.u.v0.v___0.v_source.s = NULL;
_vt380.u.v0.v___0.v_ops.data = NULL;
_vt380.u.v0.v___0.v_ops.len = 0;
break;
case 1: _vt380.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_provenance__Provenance_String(&_vt380);
v_drop_std_provenance__Provenance(&_vt379);
vstr_free(&v_text);
vstr_free(&v_path);
return _vt381;
vstr_free(&v_text);
vstr_free(&v_path);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_provenance__Provenance v_std_provenance___provenance__log_a2_fn(Vstd_provenance__Provenance * v_p, VStr v_op) {
VVec_String _vt382 = (VVec_String){0};
VVec_String v_ops = _vt382;
_vt382.data = NULL;
_vt382.len = 0;
v_drop_Vec_String(&_vt382);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt383 = ((v_i) < (vvec_Vec_String_len(&v_p->v_ops)));
if (!(_vt383)) break;
{
int64_t _vt384 = (int64_t)(v_i);
if (_vt384 < 0 || _vt384 >= v_p->v_ops.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt385 = vstr_clone(v_p->v_ops.data[_vt384]);
vvec_Vec_String_push(&v_ops, _vt385);
_vt385.s = NULL;
vstr_free(&_vt385);
v_i += ((int64_t)((int32_t)1));
}
}
vvec_Vec_String_push(&v_ops, v_op);
v_op.s = NULL;
VStr _vt386 = vstr_clone(v_p->v_source);
Vstd_provenance__Provenance _vt387 = (Vstd_provenance__Provenance){ .v_source = _vt386, .v_hash = v_p->v_hash, .v_ops = v_ops };
Vstd_provenance__Provenance _vt388 = _vt387;
v_ops.data = NULL;
v_ops.len = 0;
_vt386.s = NULL;
_vt387.v_source.s = NULL;
_vt387.v_ops.data = NULL;
_vt387.v_ops.len = 0;
v_drop_std_provenance__Provenance(&_vt387);
vstr_free(&_vt386);
v_drop_Vec_String(&v_ops);
vstr_free(&v_op);
return _vt388;
v_drop_Vec_String(&v_ops);
vstr_free(&v_op);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_provenance__TracedFrame v_std_provenance___trace__frame_a2_fn(Vstd_frame__DynamicFrame v_frame, Vstd_provenance__Provenance v_prov) {
Vstd_provenance__TracedFrame _vt389 = (Vstd_provenance__TracedFrame){ .v_frame = v_frame, .v_prov = v_prov };
Vstd_provenance__TracedFrame _vt390 = _vt389;
v_prov.v_source.s = NULL;
v_prov.v_ops.data = NULL;
v_prov.v_ops.len = 0;
v_frame.v_names.data = NULL;
v_frame.v_names.len = 0;
v_frame.v_cols.data = NULL;
v_frame.v_cols.len = 0;
_vt389.v_frame.v_names.data = NULL;
_vt389.v_frame.v_names.len = 0;
_vt389.v_frame.v_cols.data = NULL;
_vt389.v_frame.v_cols.len = 0;
_vt389.v_prov.v_source.s = NULL;
_vt389.v_prov.v_ops.data = NULL;
_vt389.v_prov.v_ops.len = 0;
v_drop_std_provenance__TracedFrame(&_vt389);
v_drop_std_provenance__Provenance(&v_prov);
v_drop_std_frame__DynamicFrame(&v_frame);
return _vt390;
v_drop_std_provenance__Provenance(&v_prov);
v_drop_std_frame__DynamicFrame(&v_frame);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_provenance__TracedFrame v_std_provenance___trace__log_a2_fn(Vstd_provenance__TracedFrame v_t, VStr v_op) {
Vstd_provenance__Provenance _vt391 = v_std_provenance___provenance__log_a2_fn(&(v_t.v_prov), v_op);
Vstd_provenance__Provenance v_np = _vt391;
v_op.s = NULL;
_vt391.v_source.s = NULL;
_vt391.v_ops.data = NULL;
_vt391.v_ops.len = 0;
v_drop_std_provenance__Provenance(&_vt391);
Vstd_provenance__TracedFrame _vt392 = (Vstd_provenance__TracedFrame){ .v_frame = v_t.v_frame, .v_prov = v_np };
Vstd_provenance__TracedFrame _vt393 = _vt392;
v_np.v_source.s = NULL;
v_np.v_ops.data = NULL;
v_np.v_ops.len = 0;
v_t.v_frame.v_names.data = NULL;
v_t.v_frame.v_names.len = 0;
v_t.v_frame.v_cols.data = NULL;
v_t.v_frame.v_cols.len = 0;
_vt392.v_frame.v_names.data = NULL;
_vt392.v_frame.v_names.len = 0;
_vt392.v_frame.v_cols.data = NULL;
_vt392.v_frame.v_cols.len = 0;
_vt392.v_prov.v_source.s = NULL;
_vt392.v_prov.v_ops.data = NULL;
_vt392.v_prov.v_ops.len = 0;
v_drop_std_provenance__TracedFrame(&_vt392);
v_drop_std_provenance__Provenance(&v_np);
vstr_free(&v_op);
v_drop_std_provenance__TracedFrame(&v_t);
return _vt393;
v_drop_std_provenance__Provenance(&v_np);
vstr_free(&v_op);
v_drop_std_provenance__TracedFrame(&v_t);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_std_provenance___prov__report_a1_fn(Vstd_provenance__Provenance * v_p) {
VStr _vt394 = vstr_from_bytes("source=", 7);
VStr _vt395 = vstr_clone(v_p->v_source);
VStr _vt396 = vstr_concat(_vt394, _vt395);
VStr _vt397 = vstr_from_bytes(" hash=", 6);
VStr _vt398 = vstr_concat(_vt396, _vt397);
VStr _vt399 = vstr_from_i64(v_p->v_hash);
VStr _vt400 = vstr_concat(_vt398, _vt399);
VStr v_h = _vt400;
_vt400.s = NULL;
vstr_free(&_vt400);
vstr_free(&_vt399);
vstr_free(&_vt398);
vstr_free(&_vt397);
vstr_free(&_vt396);
vstr_free(&_vt395);
vstr_free(&_vt394);
VStr _vt401 = vstr_from_bytes(" ops=[", 6);
VStr _vt402 = vstr_concat(v_h, _vt401);
VStr v_s = _vt402;
_vt402.s = NULL;
vstr_free(&_vt402);
vstr_free(&_vt401);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt403 = ((v_i) < (vvec_Vec_String_len(&v_p->v_ops)));
if (!(_vt403)) break;
{
if (((v_i) != ((0LL)))) {
VStr _vt404 = vstr_from_bytes(",", 1);
VStr _vt405 = vstr_concat(v_s, _vt404);
VStr _vt406 = _vt405;
_vt405.s = NULL;
vstr_free(&_vt405);
vstr_free(&_vt404);
vstr_free(&v_s);
v_s = _vt406;
}
int64_t _vt407 = (int64_t)(v_i);
if (_vt407 < 0 || _vt407 >= v_p->v_ops.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt408 = vstr_clone(v_p->v_ops.data[_vt407]);
VStr _vt409 = vstr_concat(v_s, _vt408);
VStr _vt410 = _vt409;
_vt409.s = NULL;
vstr_free(&_vt409);
vstr_free(&_vt408);
vstr_free(&v_s);
v_s = _vt410;
v_i += ((int64_t)((int32_t)1));
}
}
VStr _vt411 = vstr_from_bytes("]", 1);
VStr _vt412 = vstr_concat(v_s, _vt411);
VStr _vt413 = _vt412;
_vt412.s = NULL;
vstr_free(&_vt412);
vstr_free(&_vt411);
vstr_free(&v_s);
v_s = _vt413;
VStr _vt414 = v_s;
v_s.s = NULL;
vstr_free(&v_s);
vstr_free(&v_h);
return _vt414;
vstr_free(&v_s);
vstr_free(&v_h);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__from__table_a1_fn(Vstd_csv__CsvTable v_t) {
int64_t v_ncols = vvec_Vec_String_len(&v_t.v_header);
VVec_Vec_String _vt415 = (VVec_Vec_String){0};
VVec_Vec_String v_cols = _vt415;
_vt415.data = NULL;
_vt415.len = 0;
v_drop_Vec_Vec_String(&_vt415);
int64_t v_c = ((int64_t)((int32_t)0));
while (1) {
int _vt416 = ((v_c) < (v_ncols));
if (!(_vt416)) break;
{
VVec_String _vt417 = (VVec_String){0};
VVec_String v_col = _vt417;
_vt417.data = NULL;
_vt417.len = 0;
v_drop_Vec_String(&_vt417);
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt418 = ((v_r) < (vvec_Vec_Vec_String_len(&v_t.v_rows)));
if (!(_vt418)) break;
{
int64_t _vt419 = (int64_t)(v_r);
if (_vt419 < 0 || _vt419 >= v_t.v_rows.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt420 = v_clone_Vec_String(v_t.v_rows.data[_vt419]);
int64_t _vt421 = (int64_t)(v_c);
if (_vt421 < 0 || _vt421 >= _vt420.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt422 = vstr_clone(_vt420.data[_vt421]);
vvec_Vec_String_push(&v_col, _vt422);
_vt422.s = NULL;
vstr_free(&_vt422);
v_drop_Vec_String(&_vt420);
v_r += ((int64_t)((int32_t)1));
}
}
vvec_Vec_Vec_String_push(&v_cols, v_col);
v_col.data = NULL;
v_col.len = 0;
v_c += ((int64_t)((int32_t)1));
v_drop_Vec_String(&v_col);
}
}
int64_t v_nrows = vvec_Vec_Vec_String_len(&v_t.v_rows);
Vstd_frame__DynamicFrame _vt423 = (Vstd_frame__DynamicFrame){ .v_names = v_t.v_header, .v_cols = v_cols, .v_nrows = v_nrows };
Vstd_frame__DynamicFrame _vt424 = _vt423;
v_t.v_header.data = NULL;
v_t.v_header.len = 0;
v_cols.data = NULL;
v_cols.len = 0;
_vt423.v_names.data = NULL;
_vt423.v_names.len = 0;
_vt423.v_cols.data = NULL;
_vt423.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt423);
v_drop_Vec_Vec_String(&v_cols);
v_drop_std_csv__CsvTable(&v_t);
return _vt424;
v_drop_Vec_Vec_String(&v_cols);
v_drop_std_csv__CsvTable(&v_t);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int64_t v_std_frame___frame__nrows_a1_fn(Vstd_frame__DynamicFrame * v_f) {
int64_t _vt425 = v_f->v_nrows;
return _vt425;
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int64_t v_std_frame___frame__ncols_a1_fn(Vstd_frame__DynamicFrame * v_f) {
int64_t _vt426 = vvec_Vec_String_len(&v_f->v_names);
return _vt426;
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_frame___frame__names_a1_fn(Vstd_frame__DynamicFrame * v_f) {
VVec_String _vt427 = (VVec_String){0};
VVec_String v_out = _vt427;
_vt427.data = NULL;
_vt427.len = 0;
v_drop_Vec_String(&_vt427);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt428 = ((v_i) < (vvec_Vec_String_len(&v_f->v_names)));
if (!(_vt428)) break;
{
int64_t _vt429 = (int64_t)(v_i);
if (_vt429 < 0 || _vt429 >= v_f->v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt430 = vstr_clone(v_f->v_names.data[_vt429]);
vvec_Vec_String_push(&v_out, _vt430);
_vt430.s = NULL;
vstr_free(&_vt430);
v_i += ((int64_t)((int32_t)1));
}
}
VVec_String _vt431 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_String(&v_out);
return _vt431;
v_drop_Vec_String(&v_out);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VOption_Vec_String v_std_frame___frame__col_a2_fn(Vstd_frame__DynamicFrame * v_f, VStr v_name) {
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt432 = ((v_i) < (vvec_Vec_String_len(&v_f->v_names)));
if (!(_vt432)) break;
{
int64_t _vt433 = (int64_t)(v_i);
if (_vt433 < 0 || _vt433 >= v_f->v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt434 = vstr_clone(v_f->v_names.data[_vt433]);
if (vstr_eq(_vt434, v_name)) {
vstr_free(&_vt434);
int64_t _vt435 = (int64_t)(v_i);
if (_vt435 < 0 || _vt435 >= v_f->v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt436 = v_clone_Vec_String(v_f->v_cols.data[_vt435]);
VOption_Vec_String _vt437 = (VOption_Vec_String){ .tag = 0, .u = { .v0 = { .v___0 = _vt436 } } };
VOption_Vec_String _vt438 = _vt437;
_vt436.data = NULL;
_vt436.len = 0;
switch (_vt437.tag) {
case 0: _vt437.u.v0.v___0.data = NULL;
_vt437.u.v0.v___0.len = 0;
break;
default: break;
}
v_drop_Option_Vec_String(&_vt437);
v_drop_Vec_String(&_vt436);
vstr_free(&v_name);
return _vt438;
}
vstr_free(&_vt434);
v_i += ((int64_t)((int32_t)1));
}
}
VOption_Vec_String _vt439 = (VOption_Vec_String){ .tag = 1 };
vstr_free(&v_name);
return _vt439;
vstr_free(&v_name);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__select_a2_fn(Vstd_frame__DynamicFrame * v_f, VVec_String v_names) {
VVec_String _vt440 = (VVec_String){0};
VVec_String v_onames = _vt440;
_vt440.data = NULL;
_vt440.len = 0;
v_drop_Vec_String(&_vt440);
VVec_Vec_String _vt441 = (VVec_Vec_String){0};
VVec_Vec_String v_ocols = _vt441;
_vt441.data = NULL;
_vt441.len = 0;
v_drop_Vec_Vec_String(&_vt441);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt442 = ((v_i) < (vvec_Vec_String_len(&v_names)));
if (!(_vt442)) break;
{
int64_t _vt443 = (int64_t)(v_i);
if (_vt443 < 0 || _vt443 >= v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt444 = vstr_clone(v_names.data[_vt443]);
VStr v_want = _vt444;
_vt444.s = NULL;
vstr_free(&_vt444);
int64_t v_j = ((int64_t)((int32_t)0));
while (1) {
int _vt445 = ((v_j) < (vvec_Vec_String_len(&v_f->v_names)));
if (!(_vt445)) break;
{
int64_t _vt446 = (int64_t)(v_j);
if (_vt446 < 0 || _vt446 >= v_f->v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt447 = vstr_clone(v_f->v_names.data[_vt446]);
if (vstr_eq(_vt447, v_want)) {
int64_t _vt448 = (int64_t)(v_j);
if (_vt448 < 0 || _vt448 >= v_f->v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt449 = vstr_clone(v_f->v_names.data[_vt448]);
vvec_Vec_String_push(&v_onames, _vt449);
_vt449.s = NULL;
vstr_free(&_vt449);
int64_t _vt450 = (int64_t)(v_j);
if (_vt450 < 0 || _vt450 >= v_f->v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt451 = v_clone_Vec_String(v_f->v_cols.data[_vt450]);
vvec_Vec_Vec_String_push(&v_ocols, _vt451);
_vt451.data = NULL;
_vt451.len = 0;
v_drop_Vec_String(&_vt451);
}
vstr_free(&_vt447);
v_j += ((int64_t)((int32_t)1));
}
}
v_i += ((int64_t)((int32_t)1));
vstr_free(&v_want);
}
}
int64_t v_n = v_f->v_nrows;
Vstd_frame__DynamicFrame _vt452 = (Vstd_frame__DynamicFrame){ .v_names = v_onames, .v_cols = v_ocols, .v_nrows = v_n };
Vstd_frame__DynamicFrame _vt453 = _vt452;
v_onames.data = NULL;
v_onames.len = 0;
v_ocols.data = NULL;
v_ocols.len = 0;
_vt452.v_names.data = NULL;
_vt452.v_names.len = 0;
_vt452.v_cols.data = NULL;
_vt452.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt452);
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_String(&v_names);
return _vt453;
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_String(&v_names);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_Int64 v_std_frame___kept__indices_a2_fn(VVec_Bool v_mask, int64_t v_nrows) {
VVec_Int64 _vt454 = (VVec_Int64){0};
VVec_Int64 v_out = _vt454;
_vt454.data = NULL;
_vt454.len = 0;
v_drop_Vec_Int64(&_vt454);
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt455 = ((v_r) < (v_nrows));
if (!(_vt455)) break;
{
int _vt456;
if (((v_r) < (vvec_Vec_Bool_len(&v_mask)))) {
int64_t _vt457 = (int64_t)(v_r);
if (_vt457 < 0 || _vt457 >= v_mask.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt456 = v_mask.data[_vt457];
} else {
_vt456 = 0;
}
int v_keep = _vt456;
if (v_keep) {
vvec_Vec_Int64_push(&v_out, v_r);
}
v_r += ((int64_t)((int32_t)1));
}
}
VVec_Int64 _vt458 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_Int64(&v_out);
v_drop_Vec_Bool(&v_mask);
return _vt458;
v_drop_Vec_Int64(&v_out);
v_drop_Vec_Bool(&v_mask);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__filter__mask_a2_fn(Vstd_frame__DynamicFrame * v_f, VVec_Bool v_mask) {
VVec_Int64 _vt459 = v_std_frame___kept__indices_a2_fn(v_mask, v_f->v_nrows);
VVec_Int64 v_kept = _vt459;
v_mask.data = NULL;
v_mask.len = 0;
_vt459.data = NULL;
_vt459.len = 0;
v_drop_Vec_Int64(&_vt459);
VVec_String _vt460 = (VVec_String){0};
VVec_String v_onames = _vt460;
_vt460.data = NULL;
_vt460.len = 0;
v_drop_Vec_String(&_vt460);
VVec_Vec_String _vt461 = (VVec_Vec_String){0};
VVec_Vec_String v_ocols = _vt461;
_vt461.data = NULL;
_vt461.len = 0;
v_drop_Vec_Vec_String(&_vt461);
int64_t v_c = ((int64_t)((int32_t)0));
while (1) {
int _vt462 = ((v_c) < (vvec_Vec_String_len(&v_f->v_names)));
if (!(_vt462)) break;
{
int64_t _vt463 = (int64_t)(v_c);
if (_vt463 < 0 || _vt463 >= v_f->v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt464 = vstr_clone(v_f->v_names.data[_vt463]);
vvec_Vec_String_push(&v_onames, _vt464);
_vt464.s = NULL;
vstr_free(&_vt464);
int64_t _vt465 = (int64_t)(v_c);
if (_vt465 < 0 || _vt465 >= v_f->v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt466 = v_clone_Vec_String(v_f->v_cols.data[_vt465]);
VVec_String v_col = _vt466;
_vt466.data = NULL;
_vt466.len = 0;
v_drop_Vec_String(&_vt466);
VVec_String _vt467 = (VVec_String){0};
VVec_String v_ncol = _vt467;
_vt467.data = NULL;
_vt467.len = 0;
v_drop_Vec_String(&_vt467);
int64_t v_k = ((int64_t)((int32_t)0));
while (1) {
int _vt468 = ((v_k) < (vvec_Vec_Int64_len(&v_kept)));
if (!(_vt468)) break;
{
int64_t _vt469 = (int64_t)(v_k);
if (_vt469 < 0 || _vt469 >= v_kept.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt470 = (int64_t)(v_kept.data[_vt469]);
if (_vt470 < 0 || _vt470 >= v_col.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt471 = vstr_clone(v_col.data[_vt470]);
vvec_Vec_String_push(&v_ncol, _vt471);
_vt471.s = NULL;
vstr_free(&_vt471);
v_k += ((int64_t)((int32_t)1));
}
}
vvec_Vec_Vec_String_push(&v_ocols, v_ncol);
v_ncol.data = NULL;
v_ncol.len = 0;
v_c += ((int64_t)((int32_t)1));
v_drop_Vec_String(&v_ncol);
v_drop_Vec_String(&v_col);
}
}
int64_t v_n = vvec_Vec_Int64_len(&v_kept);
Vstd_frame__DynamicFrame _vt472 = (Vstd_frame__DynamicFrame){ .v_names = v_onames, .v_cols = v_ocols, .v_nrows = v_n };
Vstd_frame__DynamicFrame _vt473 = _vt472;
v_onames.data = NULL;
v_onames.len = 0;
v_ocols.data = NULL;
v_ocols.len = 0;
_vt472.v_names.data = NULL;
_vt472.v_names.len = 0;
_vt472.v_cols.data = NULL;
_vt472.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt472);
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_Int64(&v_kept);
v_drop_Vec_Bool(&v_mask);
return _vt473;
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_Int64(&v_kept);
v_drop_Vec_Bool(&v_mask);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__group__count_a2_fn(Vstd_frame__DynamicFrame * v_f, VStr v_key) {
VStr _vt474 = vstr_clone(v_key);
VStr v_keyname = _vt474;
_vt474.s = NULL;
vstr_free(&_vt474);
VVec_String _vt475 = (VVec_String){0};
VVec_String v_no__col = _vt475;
_vt475.data = NULL;
_vt475.len = 0;
v_drop_Vec_String(&_vt475);
VOption_Vec_String _vt476 = v_std_frame___frame__col_a2_fn(v_f, v_key);
v_key.s = NULL;
VVec_String _vt477 = (VVec_String){0};
if ((_vt476.tag == 0)) {
VVec_String v_c = _vt476.u.v0.v___0;
_vt476.u.v0.v___0.data = NULL;
_vt476.u.v0.v___0.len = 0;
_vt477 = v_c;
v_c.data = NULL;
v_c.len = 0;
v_drop_Vec_String(&v_c);
goto _vt478;
}
if ((_vt476.tag == 1)) {
_vt477 = v_no__col;
v_no__col.data = NULL;
v_no__col.len = 0;
goto _vt478;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt478:;
VVec_String v_keycol = _vt477;
_vt477.data = NULL;
_vt477.len = 0;
v_drop_Vec_String(&_vt477);
v_drop_Option_Vec_String(&_vt476);
VVec_String _vt479 = (VVec_String){0};
VVec_String v_keys = _vt479;
_vt479.data = NULL;
_vt479.len = 0;
v_drop_Vec_String(&_vt479);
VVec_Int64 _vt480 = (VVec_Int64){0};
VVec_Int64 v_counts = _vt480;
_vt480.data = NULL;
_vt480.len = 0;
v_drop_Vec_Int64(&_vt480);
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt481 = ((v_r) < (vvec_Vec_String_len(&v_keycol)));
if (!(_vt481)) break;
{
int64_t _vt482 = (int64_t)(v_r);
if (_vt482 < 0 || _vt482 >= v_keycol.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt483 = vstr_clone(v_keycol.data[_vt482]);
VStr v_k = _vt483;
_vt483.s = NULL;
vstr_free(&_vt483);
int64_t v_g = ((int64_t)((((int32_t)0) - ((int32_t)1))));
int64_t v_j = ((int64_t)((int32_t)0));
while (1) {
int _vt484 = ((v_j) < (vvec_Vec_String_len(&v_keys)));
if (!(_vt484)) break;
{
int64_t _vt485 = (int64_t)(v_j);
if (_vt485 < 0 || _vt485 >= v_keys.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt486 = vstr_clone(v_keys.data[_vt485]);
if (vstr_eq(_vt486, v_k)) {
v_g = v_j;
}
vstr_free(&_vt486);
v_j += ((int64_t)((int32_t)1));
}
}
if (((v_g) < ((0LL)))) {
vvec_Vec_String_push(&v_keys, v_k);
v_k.s = NULL;
vvec_Vec_Int64_push(&v_counts, ((int64_t)((int32_t)1)));
} else {
int64_t _vt487 = (int64_t)(v_g);
if (_vt487 < 0 || _vt487 >= v_counts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt488 = (int64_t)(v_g);
if (_vt488 < 0 || _vt488 >= v_counts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_counts.data[_vt487] = ((v_counts.data[_vt488]) + ((1LL)));
}
v_r += ((int64_t)((int32_t)1));
vstr_free(&v_k);
}
}
VVec_String _vt489 = (VVec_String){0};
VVec_String v_scounts = _vt489;
_vt489.data = NULL;
_vt489.len = 0;
v_drop_Vec_String(&_vt489);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt490 = ((v_i) < (vvec_Vec_Int64_len(&v_counts)));
if (!(_vt490)) break;
{
int64_t _vt491 = (int64_t)(v_i);
if (_vt491 < 0 || _vt491 >= v_counts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt492 = vstr_from_i64(v_counts.data[_vt491]);
vvec_Vec_String_push(&v_scounts, _vt492);
_vt492.s = NULL;
vstr_free(&_vt492);
v_i += ((int64_t)((int32_t)1));
}
}
int64_t v_n = vvec_Vec_String_len(&v_keys);
VVec_String _vt493 = (VVec_String){ .data = (VStr*)valloc_or_abort((size_t)2 * sizeof(VStr)), .len = 2, .cap = 2 };
_vt493.data[0] = v_keyname;
VStr _vt494 = vstr_from_bytes("count", 5);
_vt493.data[1] = _vt494;
v_keyname.s = NULL;
_vt494.s = NULL;
VVec_Vec_String _vt495 = (VVec_Vec_String){ .data = (VVec_String*)valloc_or_abort((size_t)2 * sizeof(VVec_String)), .len = 2, .cap = 2 };
_vt495.data[0] = v_keys;
_vt495.data[1] = v_scounts;
v_keys.data = NULL;
v_keys.len = 0;
v_scounts.data = NULL;
v_scounts.len = 0;
Vstd_frame__DynamicFrame _vt496 = (Vstd_frame__DynamicFrame){ .v_names = _vt493, .v_cols = _vt495, .v_nrows = v_n };
Vstd_frame__DynamicFrame _vt497 = _vt496;
_vt493.data = NULL;
_vt493.len = 0;
_vt495.data = NULL;
_vt495.len = 0;
_vt496.v_names.data = NULL;
_vt496.v_names.len = 0;
_vt496.v_cols.data = NULL;
_vt496.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt496);
v_drop_Vec_Vec_String(&_vt495);
vstr_free(&_vt494);
v_drop_Vec_String(&_vt493);
v_drop_Vec_String(&v_scounts);
v_drop_Vec_Int64(&v_counts);
v_drop_Vec_String(&v_keys);
v_drop_Vec_String(&v_keycol);
v_drop_Vec_String(&v_no__col);
vstr_free(&v_keyname);
vstr_free(&v_key);
return _vt497;
v_drop_Vec_String(&v_scounts);
v_drop_Vec_Int64(&v_counts);
v_drop_Vec_String(&v_keys);
v_drop_Vec_String(&v_keycol);
v_drop_Vec_String(&v_no__col);
vstr_free(&v_keyname);
vstr_free(&v_key);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__group__sum_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_key, VStr v_value) {
VStr _vt498 = vstr_clone(v_key);
VStr v_keyname = _vt498;
_vt498.s = NULL;
vstr_free(&_vt498);
VVec_String _vt499 = (VVec_String){0};
VVec_String v_no__col = _vt499;
_vt499.data = NULL;
_vt499.len = 0;
v_drop_Vec_String(&_vt499);
VOption_Vec_String _vt500 = v_std_frame___frame__col_a2_fn(v_f, v_key);
v_key.s = NULL;
VVec_String _vt501 = (VVec_String){0};
if ((_vt500.tag == 0)) {
VVec_String v_c = _vt500.u.v0.v___0;
_vt500.u.v0.v___0.data = NULL;
_vt500.u.v0.v___0.len = 0;
_vt501 = v_c;
v_c.data = NULL;
v_c.len = 0;
v_drop_Vec_String(&v_c);
goto _vt502;
}
if ((_vt500.tag == 1)) {
_vt501 = v_no__col;
v_no__col.data = NULL;
v_no__col.len = 0;
goto _vt502;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt502:;
VVec_String v_keycol = _vt501;
_vt501.data = NULL;
_vt501.len = 0;
v_drop_Vec_String(&_vt501);
v_drop_Option_Vec_String(&_vt500);
VVec_String _vt503 = (VVec_String){0};
VVec_String v_no__col2 = _vt503;
_vt503.data = NULL;
_vt503.len = 0;
v_drop_Vec_String(&_vt503);
VOption_Vec_String _vt504 = v_std_frame___frame__col_a2_fn(v_f, v_value);
v_value.s = NULL;
VVec_String _vt505 = (VVec_String){0};
if ((_vt504.tag == 0)) {
VVec_String v_c = _vt504.u.v0.v___0;
_vt504.u.v0.v___0.data = NULL;
_vt504.u.v0.v___0.len = 0;
_vt505 = v_c;
v_c.data = NULL;
v_c.len = 0;
v_drop_Vec_String(&v_c);
goto _vt506;
}
if ((_vt504.tag == 1)) {
_vt505 = v_no__col2;
v_no__col2.data = NULL;
v_no__col2.len = 0;
goto _vt506;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt506:;
VVec_String v_valcol = _vt505;
_vt505.data = NULL;
_vt505.len = 0;
v_drop_Vec_String(&_vt505);
v_drop_Option_Vec_String(&_vt504);
VVec_String _vt507 = (VVec_String){0};
VVec_String v_keys = _vt507;
_vt507.data = NULL;
_vt507.len = 0;
v_drop_Vec_String(&_vt507);
VVec_Float64 _vt508 = (VVec_Float64){0};
VVec_Float64 v_sums = _vt508;
_vt508.data = NULL;
_vt508.len = 0;
v_drop_Vec_Float64(&_vt508);
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt509 = ((v_r) < (vvec_Vec_String_len(&v_keycol)));
if (!(_vt509)) break;
{
int64_t _vt510 = (int64_t)(v_r);
if (_vt510 < 0 || _vt510 >= v_keycol.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt511 = vstr_clone(v_keycol.data[_vt510]);
VStr v_k = _vt511;
_vt511.s = NULL;
vstr_free(&_vt511);
int64_t v_g = ((int64_t)((((int32_t)0) - ((int32_t)1))));
int64_t v_j = ((int64_t)((int32_t)0));
while (1) {
int _vt512 = ((v_j) < (vvec_Vec_String_len(&v_keys)));
if (!(_vt512)) break;
{
int64_t _vt513 = (int64_t)(v_j);
if (_vt513 < 0 || _vt513 >= v_keys.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt514 = vstr_clone(v_keys.data[_vt513]);
if (vstr_eq(_vt514, v_k)) {
v_g = v_j;
}
vstr_free(&_vt514);
v_j += ((int64_t)((int32_t)1));
}
}
int64_t _vt515 = (int64_t)(v_r);
if (_vt515 < 0 || _vt515 >= v_valcol.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt516 = vstr_clone(v_valcol.data[_vt515]);
VOption_Float64 v_parsed = vstr_parse_float(_vt516);
vstr_free(&_vt516);
int _vt517 = (int){0};
if ((v_parsed.tag == 0)) {
double v_x = v_parsed.u.v0.v___0;
_vt517 = 0;
goto _vt518;
}
if ((v_parsed.tag == 1)) {
_vt517 = 1;
goto _vt518;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt518:;
int v_isna = _vt517;
double _vt519 = (double){0};
if ((v_parsed.tag == 0)) {
double v_x = v_parsed.u.v0.v___0;
_vt519 = v_x;
goto _vt520;
}
if ((v_parsed.tag == 1)) {
_vt519 = 0.0;
goto _vt520;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt520:;
double v_amount = _vt519;
if (((v_g) < ((0LL)))) {
vvec_Vec_String_push(&v_keys, v_k);
v_k.s = NULL;
if (v_isna) {
vvec_Vec_Float64_push(&v_sums, 0.0);
} else {
vvec_Vec_Float64_push(&v_sums, v_amount);
}
0;
} else {
if ((!(v_isna))) {
int64_t _vt521 = (int64_t)(v_g);
if (_vt521 < 0 || _vt521 >= v_sums.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt522 = (int64_t)(v_g);
if (_vt522 < 0 || _vt522 >= v_sums.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_sums.data[_vt521] = ((v_sums.data[_vt522]) + (v_amount));
}
}
v_r += ((int64_t)((int32_t)1));
vstr_free(&v_k);
}
}
VVec_String _vt523 = (VVec_String){0};
VVec_String v_ssums = _vt523;
_vt523.data = NULL;
_vt523.len = 0;
v_drop_Vec_String(&_vt523);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt524 = ((v_i) < (vvec_Vec_Float64_len(&v_sums)));
if (!(_vt524)) break;
{
int64_t _vt525 = (int64_t)(v_i);
if (_vt525 < 0 || _vt525 >= v_sums.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt526 = vstr_from_f64(v_sums.data[_vt525]);
vvec_Vec_String_push(&v_ssums, _vt526);
_vt526.s = NULL;
vstr_free(&_vt526);
v_i += ((int64_t)((int32_t)1));
}
}
int64_t v_n = vvec_Vec_String_len(&v_keys);
VVec_String _vt527 = (VVec_String){ .data = (VStr*)valloc_or_abort((size_t)2 * sizeof(VStr)), .len = 2, .cap = 2 };
_vt527.data[0] = v_keyname;
VStr _vt528 = vstr_from_bytes("sum", 3);
_vt527.data[1] = _vt528;
v_keyname.s = NULL;
_vt528.s = NULL;
VVec_Vec_String _vt529 = (VVec_Vec_String){ .data = (VVec_String*)valloc_or_abort((size_t)2 * sizeof(VVec_String)), .len = 2, .cap = 2 };
_vt529.data[0] = v_keys;
_vt529.data[1] = v_ssums;
v_keys.data = NULL;
v_keys.len = 0;
v_ssums.data = NULL;
v_ssums.len = 0;
Vstd_frame__DynamicFrame _vt530 = (Vstd_frame__DynamicFrame){ .v_names = _vt527, .v_cols = _vt529, .v_nrows = v_n };
Vstd_frame__DynamicFrame _vt531 = _vt530;
_vt527.data = NULL;
_vt527.len = 0;
_vt529.data = NULL;
_vt529.len = 0;
_vt530.v_names.data = NULL;
_vt530.v_names.len = 0;
_vt530.v_cols.data = NULL;
_vt530.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt530);
v_drop_Vec_Vec_String(&_vt529);
vstr_free(&_vt528);
v_drop_Vec_String(&_vt527);
v_drop_Vec_String(&v_ssums);
v_drop_Vec_Float64(&v_sums);
v_drop_Vec_String(&v_keys);
v_drop_Vec_String(&v_valcol);
v_drop_Vec_String(&v_no__col2);
v_drop_Vec_String(&v_keycol);
v_drop_Vec_String(&v_no__col);
vstr_free(&v_keyname);
vstr_free(&v_value);
vstr_free(&v_key);
return _vt531;
v_drop_Vec_String(&v_ssums);
v_drop_Vec_Float64(&v_sums);
v_drop_Vec_String(&v_keys);
v_drop_Vec_String(&v_valcol);
v_drop_Vec_String(&v_no__col2);
v_drop_Vec_String(&v_keycol);
v_drop_Vec_String(&v_no__col);
vstr_free(&v_keyname);
vstr_free(&v_value);
vstr_free(&v_key);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__group__mean_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_key, VStr v_value) {
VStr _vt532 = vstr_clone(v_key);
VStr v_keyname = _vt532;
_vt532.s = NULL;
vstr_free(&_vt532);
VVec_String _vt533 = (VVec_String){0};
VVec_String v_no__col = _vt533;
_vt533.data = NULL;
_vt533.len = 0;
v_drop_Vec_String(&_vt533);
VOption_Vec_String _vt534 = v_std_frame___frame__col_a2_fn(v_f, v_key);
v_key.s = NULL;
VVec_String _vt535 = (VVec_String){0};
if ((_vt534.tag == 0)) {
VVec_String v_c = _vt534.u.v0.v___0;
_vt534.u.v0.v___0.data = NULL;
_vt534.u.v0.v___0.len = 0;
_vt535 = v_c;
v_c.data = NULL;
v_c.len = 0;
v_drop_Vec_String(&v_c);
goto _vt536;
}
if ((_vt534.tag == 1)) {
_vt535 = v_no__col;
v_no__col.data = NULL;
v_no__col.len = 0;
goto _vt536;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt536:;
VVec_String v_keycol = _vt535;
_vt535.data = NULL;
_vt535.len = 0;
v_drop_Vec_String(&_vt535);
v_drop_Option_Vec_String(&_vt534);
VVec_String _vt537 = (VVec_String){0};
VVec_String v_no__col2 = _vt537;
_vt537.data = NULL;
_vt537.len = 0;
v_drop_Vec_String(&_vt537);
VOption_Vec_String _vt538 = v_std_frame___frame__col_a2_fn(v_f, v_value);
v_value.s = NULL;
VVec_String _vt539 = (VVec_String){0};
if ((_vt538.tag == 0)) {
VVec_String v_c = _vt538.u.v0.v___0;
_vt538.u.v0.v___0.data = NULL;
_vt538.u.v0.v___0.len = 0;
_vt539 = v_c;
v_c.data = NULL;
v_c.len = 0;
v_drop_Vec_String(&v_c);
goto _vt540;
}
if ((_vt538.tag == 1)) {
_vt539 = v_no__col2;
v_no__col2.data = NULL;
v_no__col2.len = 0;
goto _vt540;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt540:;
VVec_String v_valcol = _vt539;
_vt539.data = NULL;
_vt539.len = 0;
v_drop_Vec_String(&_vt539);
v_drop_Option_Vec_String(&_vt538);
VVec_String _vt541 = (VVec_String){0};
VVec_String v_keys = _vt541;
_vt541.data = NULL;
_vt541.len = 0;
v_drop_Vec_String(&_vt541);
VVec_Float64 _vt542 = (VVec_Float64){0};
VVec_Float64 v_sums = _vt542;
_vt542.data = NULL;
_vt542.len = 0;
v_drop_Vec_Float64(&_vt542);
VVec_Int64 _vt543 = (VVec_Int64){0};
VVec_Int64 v_counts = _vt543;
_vt543.data = NULL;
_vt543.len = 0;
v_drop_Vec_Int64(&_vt543);
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt544 = ((v_r) < (vvec_Vec_String_len(&v_keycol)));
if (!(_vt544)) break;
{
int64_t _vt545 = (int64_t)(v_r);
if (_vt545 < 0 || _vt545 >= v_keycol.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt546 = vstr_clone(v_keycol.data[_vt545]);
VStr v_k = _vt546;
_vt546.s = NULL;
vstr_free(&_vt546);
int64_t v_g = ((int64_t)((((int32_t)0) - ((int32_t)1))));
int64_t v_j = ((int64_t)((int32_t)0));
while (1) {
int _vt547 = ((v_j) < (vvec_Vec_String_len(&v_keys)));
if (!(_vt547)) break;
{
int64_t _vt548 = (int64_t)(v_j);
if (_vt548 < 0 || _vt548 >= v_keys.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt549 = vstr_clone(v_keys.data[_vt548]);
if (vstr_eq(_vt549, v_k)) {
v_g = v_j;
}
vstr_free(&_vt549);
v_j += ((int64_t)((int32_t)1));
}
}
int64_t _vt550 = (int64_t)(v_r);
if (_vt550 < 0 || _vt550 >= v_valcol.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt551 = vstr_clone(v_valcol.data[_vt550]);
VOption_Float64 v_parsed = vstr_parse_float(_vt551);
vstr_free(&_vt551);
int _vt552 = (int){0};
if ((v_parsed.tag == 0)) {
double v_x = v_parsed.u.v0.v___0;
_vt552 = 0;
goto _vt553;
}
if ((v_parsed.tag == 1)) {
_vt552 = 1;
goto _vt553;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt553:;
int v_isna = _vt552;
double _vt554 = (double){0};
if ((v_parsed.tag == 0)) {
double v_x = v_parsed.u.v0.v___0;
_vt554 = v_x;
goto _vt555;
}
if ((v_parsed.tag == 1)) {
_vt554 = 0.0;
goto _vt555;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt555:;
double v_amount = _vt554;
if (((v_g) < ((0LL)))) {
vvec_Vec_String_push(&v_keys, v_k);
v_k.s = NULL;
if (v_isna) {
vvec_Vec_Float64_push(&v_sums, 0.0);
vvec_Vec_Int64_push(&v_counts, ((int64_t)((int32_t)0)));
} else {
vvec_Vec_Float64_push(&v_sums, v_amount);
vvec_Vec_Int64_push(&v_counts, ((int64_t)((int32_t)1)));
}
0;
} else {
if ((!(v_isna))) {
int64_t _vt556 = (int64_t)(v_g);
if (_vt556 < 0 || _vt556 >= v_sums.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt557 = (int64_t)(v_g);
if (_vt557 < 0 || _vt557 >= v_sums.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_sums.data[_vt556] = ((v_sums.data[_vt557]) + (v_amount));
int64_t _vt558 = (int64_t)(v_g);
if (_vt558 < 0 || _vt558 >= v_counts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt559 = (int64_t)(v_g);
if (_vt559 < 0 || _vt559 >= v_counts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_counts.data[_vt558] = ((v_counts.data[_vt559]) + ((1LL)));
}
}
v_r += ((int64_t)((int32_t)1));
vstr_free(&v_k);
}
}
VVec_String _vt560 = (VVec_String){0};
VVec_String v_scells = _vt560;
_vt560.data = NULL;
_vt560.len = 0;
v_drop_Vec_String(&_vt560);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt561 = ((v_i) < (vvec_Vec_Float64_len(&v_sums)));
if (!(_vt561)) break;
{
int64_t _vt562 = (int64_t)(v_i);
if (_vt562 < 0 || _vt562 >= v_counts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt563 = (VStr){0};
if (((v_counts.data[_vt562]) == ((0LL)))) {
VStr _vt564 = vstr_from_bytes("NA", 2);
_vt563 = _vt564;
_vt564.s = NULL;
vstr_free(&_vt564);
} else {
int64_t _vt565 = (int64_t)(v_i);
if (_vt565 < 0 || _vt565 >= v_sums.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt566 = (int64_t)(v_i);
if (_vt566 < 0 || _vt566 >= v_counts.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt567 = vstr_from_f64(((v_sums.data[_vt565]) / (((double)(v_counts.data[_vt566])))));
_vt563 = _vt567;
_vt567.s = NULL;
vstr_free(&_vt567);
}
VStr v_cell = _vt563;
_vt563.s = NULL;
vstr_free(&_vt563);
vvec_Vec_String_push(&v_scells, v_cell);
v_cell.s = NULL;
v_i += ((int64_t)((int32_t)1));
vstr_free(&v_cell);
}
}
int64_t v_n = vvec_Vec_String_len(&v_keys);
VVec_String _vt568 = (VVec_String){ .data = (VStr*)valloc_or_abort((size_t)2 * sizeof(VStr)), .len = 2, .cap = 2 };
_vt568.data[0] = v_keyname;
VStr _vt569 = vstr_from_bytes("mean", 4);
_vt568.data[1] = _vt569;
v_keyname.s = NULL;
_vt569.s = NULL;
VVec_Vec_String _vt570 = (VVec_Vec_String){ .data = (VVec_String*)valloc_or_abort((size_t)2 * sizeof(VVec_String)), .len = 2, .cap = 2 };
_vt570.data[0] = v_keys;
_vt570.data[1] = v_scells;
v_keys.data = NULL;
v_keys.len = 0;
v_scells.data = NULL;
v_scells.len = 0;
Vstd_frame__DynamicFrame _vt571 = (Vstd_frame__DynamicFrame){ .v_names = _vt568, .v_cols = _vt570, .v_nrows = v_n };
Vstd_frame__DynamicFrame _vt572 = _vt571;
_vt568.data = NULL;
_vt568.len = 0;
_vt570.data = NULL;
_vt570.len = 0;
_vt571.v_names.data = NULL;
_vt571.v_names.len = 0;
_vt571.v_cols.data = NULL;
_vt571.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt571);
v_drop_Vec_Vec_String(&_vt570);
vstr_free(&_vt569);
v_drop_Vec_String(&_vt568);
v_drop_Vec_String(&v_scells);
v_drop_Vec_Int64(&v_counts);
v_drop_Vec_Float64(&v_sums);
v_drop_Vec_String(&v_keys);
v_drop_Vec_String(&v_valcol);
v_drop_Vec_String(&v_no__col2);
v_drop_Vec_String(&v_keycol);
v_drop_Vec_String(&v_no__col);
vstr_free(&v_keyname);
vstr_free(&v_value);
vstr_free(&v_key);
return _vt572;
v_drop_Vec_String(&v_scells);
v_drop_Vec_Int64(&v_counts);
v_drop_Vec_Float64(&v_sums);
v_drop_Vec_String(&v_keys);
v_drop_Vec_String(&v_valcol);
v_drop_Vec_String(&v_no__col2);
v_drop_Vec_String(&v_keycol);
v_drop_Vec_String(&v_no__col);
vstr_free(&v_keyname);
vstr_free(&v_value);
vstr_free(&v_key);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int64_t v_std_frame___col__index_a2_fn(VVec_String v_names, VStr v_want) {
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt573 = ((v_i) < (vvec_Vec_String_len(&v_names)));
if (!(_vt573)) break;
{
int64_t _vt574 = (int64_t)(v_i);
if (_vt574 < 0 || _vt574 >= v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt575 = vstr_clone(v_names.data[_vt574]);
if (vstr_eq(_vt575, v_want)) {
vstr_free(&_vt575);
int64_t _vt576 = v_i;
vstr_free(&v_want);
v_drop_Vec_String(&v_names);
return _vt576;
}
vstr_free(&_vt575);
v_i += ((int64_t)((int32_t)1));
}
}
int64_t _vt577 = (((0LL) - (1LL)));
vstr_free(&v_want);
v_drop_Vec_String(&v_names);
return _vt577;
vstr_free(&v_want);
v_drop_Vec_String(&v_names);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__JoinAudit v_std_frame___join__audit__new_a6_fn(int64_t v_matched, int64_t v_left__only, int64_t v_right__only, int64_t v_left__rows, int64_t v_right__rows, int64_t v_out__rows) {
Vstd_frame__JoinAudit _vt578 = (Vstd_frame__JoinAudit){ .v_matched = v_matched, .v_left__only = v_left__only, .v_right__only = v_right__only, .v_left__rows = v_left__rows, .v_right__rows = v_right__rows, .v_out__rows = v_out__rows };
return _vt578;
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_std_frame___audit__summary_a1_fn(Vstd_frame__JoinAudit * v_a) {
VStr _vt579 = vstr_from_bytes("matched=", 8);
VStr _vt580 = vstr_from_i64(v_a->v_matched);
VStr _vt581 = vstr_concat(_vt579, _vt580);
VStr _vt582 = vstr_from_bytes(" left_only=", 11);
VStr _vt583 = vstr_concat(_vt581, _vt582);
VStr _vt584 = vstr_from_i64(v_a->v_left__only);
VStr _vt585 = vstr_concat(_vt583, _vt584);
VStr v_s1 = _vt585;
_vt585.s = NULL;
vstr_free(&_vt585);
vstr_free(&_vt584);
vstr_free(&_vt583);
vstr_free(&_vt582);
vstr_free(&_vt581);
vstr_free(&_vt580);
vstr_free(&_vt579);
VStr _vt586 = vstr_from_bytes(" right_only=", 12);
VStr _vt587 = vstr_concat(v_s1, _vt586);
VStr _vt588 = vstr_from_i64(v_a->v_right__only);
VStr _vt589 = vstr_concat(_vt587, _vt588);
VStr _vt590 = vstr_from_bytes(" out=", 5);
VStr _vt591 = vstr_concat(_vt589, _vt590);
VStr _vt592 = vstr_from_i64(v_a->v_out__rows);
VStr _vt593 = vstr_concat(_vt591, _vt592);
VStr v_s2 = _vt593;
_vt593.s = NULL;
vstr_free(&_vt593);
vstr_free(&_vt592);
vstr_free(&_vt591);
vstr_free(&_vt590);
vstr_free(&_vt589);
vstr_free(&_vt588);
vstr_free(&_vt587);
vstr_free(&_vt586);
VStr _vt594 = v_s2;
v_s2.s = NULL;
vstr_free(&v_s2);
vstr_free(&v_s1);
return _vt594;
vstr_free(&v_s2);
vstr_free(&v_s1);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VResult_std_frame__JoinResult_String v_std_frame___join__core_a5_fn(Vstd_frame__DynamicFrame * v_left, VStr v_lkey, Vstd_frame__DynamicFrame * v_right, VStr v_rkey, int v_keep__left) {
VVec_String _vt595 = v_clone_Vec_String(v_left->v_names);
VStr _vt596 = vstr_clone(v_lkey);
int64_t v_li = v_std_frame___col__index_a2_fn(_vt595, _vt596);
_vt595.data = NULL;
_vt595.len = 0;
_vt596.s = NULL;
vstr_free(&_vt596);
v_drop_Vec_String(&_vt595);
VVec_String _vt597 = v_clone_Vec_String(v_right->v_names);
VStr _vt598 = vstr_clone(v_rkey);
int64_t v_ri = v_std_frame___col__index_a2_fn(_vt597, _vt598);
_vt597.data = NULL;
_vt597.len = 0;
_vt598.s = NULL;
vstr_free(&_vt598);
v_drop_Vec_String(&_vt597);
if (((v_li) < ((0LL)))) {
VStr _vt599 = vstr_from_bytes("join: left frame has no column ", 31);
VStr _vt600 = vstr_concat(_vt599, v_lkey);
VResult_std_frame__JoinResult_String _vt601 = (VResult_std_frame__JoinResult_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt600 } } };
VResult_std_frame__JoinResult_String _vt602 = _vt601;
_vt600.s = NULL;
switch (_vt601.tag) {
case 0: _vt601.u.v0.v___0.v_frame.v_names.data = NULL;
_vt601.u.v0.v___0.v_frame.v_names.len = 0;
_vt601.u.v0.v___0.v_frame.v_cols.data = NULL;
_vt601.u.v0.v___0.v_frame.v_cols.len = 0;
break;
case 1: _vt601.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_frame__JoinResult_String(&_vt601);
vstr_free(&_vt600);
vstr_free(&_vt599);
vstr_free(&v_rkey);
vstr_free(&v_lkey);
return _vt602;
}
if (((v_ri) < ((0LL)))) {
VStr _vt603 = vstr_from_bytes("join: right frame has no column ", 32);
VStr _vt604 = vstr_concat(_vt603, v_rkey);
VResult_std_frame__JoinResult_String _vt605 = (VResult_std_frame__JoinResult_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt604 } } };
VResult_std_frame__JoinResult_String _vt606 = _vt605;
_vt604.s = NULL;
switch (_vt605.tag) {
case 0: _vt605.u.v0.v___0.v_frame.v_names.data = NULL;
_vt605.u.v0.v___0.v_frame.v_names.len = 0;
_vt605.u.v0.v___0.v_frame.v_cols.data = NULL;
_vt605.u.v0.v___0.v_frame.v_cols.len = 0;
break;
case 1: _vt605.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_frame__JoinResult_String(&_vt605);
vstr_free(&_vt604);
vstr_free(&_vt603);
vstr_free(&v_rkey);
vstr_free(&v_lkey);
return _vt606;
}
VVec_String _vt607 = (VVec_String){0};
VVec_String v_onames = _vt607;
_vt607.data = NULL;
_vt607.len = 0;
v_drop_Vec_String(&_vt607);
int64_t v_c = ((int64_t)((int32_t)0));
while (1) {
int _vt608 = ((v_c) < (vvec_Vec_String_len(&v_left->v_names)));
if (!(_vt608)) break;
{
int64_t _vt609 = (int64_t)(v_c);
if (_vt609 < 0 || _vt609 >= v_left->v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt610 = vstr_clone(v_left->v_names.data[_vt609]);
vvec_Vec_String_push(&v_onames, _vt610);
_vt610.s = NULL;
vstr_free(&_vt610);
v_c += ((int64_t)((int32_t)1));
}
}
int64_t v_rc = ((int64_t)((int32_t)0));
while (1) {
int _vt611 = ((v_rc) < (vvec_Vec_String_len(&v_right->v_names)));
if (!(_vt611)) break;
{
if (((v_rc) != (v_ri))) {
int64_t _vt612 = (int64_t)(v_rc);
if (_vt612 < 0 || _vt612 >= v_right->v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt613 = vstr_clone(v_right->v_names.data[_vt612]);
vvec_Vec_String_push(&v_onames, _vt613);
_vt613.s = NULL;
vstr_free(&_vt613);
}
v_rc += ((int64_t)((int32_t)1));
}
}
VVec_Vec_String _vt614 = (VVec_Vec_String){0};
VVec_Vec_String v_orows = _vt614;
_vt614.data = NULL;
_vt614.len = 0;
v_drop_Vec_Vec_String(&_vt614);
int64_t v_matched = ((int64_t)((int32_t)0));
int64_t v_left__only = ((int64_t)((int32_t)0));
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt615 = ((v_r) < (v_left->v_nrows));
if (!(_vt615)) break;
{
int64_t _vt616 = (int64_t)(v_li);
if (_vt616 < 0 || _vt616 >= v_left->v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt617 = v_clone_Vec_String(v_left->v_cols.data[_vt616]);
int64_t _vt618 = (int64_t)(v_r);
if (_vt618 < 0 || _vt618 >= _vt617.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt619 = vstr_clone(_vt617.data[_vt618]);
VStr v_lval = _vt619;
_vt619.s = NULL;
vstr_free(&_vt619);
v_drop_Vec_String(&_vt617);
int64_t v_hits = ((int64_t)((int32_t)0));
int64_t v_q = ((int64_t)((int32_t)0));
while (1) {
int _vt620 = ((v_q) < (v_right->v_nrows));
if (!(_vt620)) break;
{
int64_t _vt621 = (int64_t)(v_ri);
if (_vt621 < 0 || _vt621 >= v_right->v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt622 = v_clone_Vec_String(v_right->v_cols.data[_vt621]);
int64_t _vt623 = (int64_t)(v_q);
if (_vt623 < 0 || _vt623 >= _vt622.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt624 = vstr_clone(_vt622.data[_vt623]);
if (vstr_eq(_vt624, v_lval)) {
VVec_String _vt625 = (VVec_String){0};
VVec_String v_row = _vt625;
_vt625.data = NULL;
_vt625.len = 0;
v_drop_Vec_String(&_vt625);
int64_t v_lc = ((int64_t)((int32_t)0));
while (1) {
int _vt626 = ((v_lc) < (vvec_Vec_String_len(&v_left->v_names)));
if (!(_vt626)) break;
{
int64_t _vt627 = (int64_t)(v_lc);
if (_vt627 < 0 || _vt627 >= v_left->v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt628 = v_clone_Vec_String(v_left->v_cols.data[_vt627]);
int64_t _vt629 = (int64_t)(v_r);
if (_vt629 < 0 || _vt629 >= _vt628.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt630 = vstr_clone(_vt628.data[_vt629]);
vvec_Vec_String_push(&v_row, _vt630);
_vt630.s = NULL;
vstr_free(&_vt630);
v_drop_Vec_String(&_vt628);
v_lc += ((int64_t)((int32_t)1));
}
}
int64_t v_rc2 = ((int64_t)((int32_t)0));
while (1) {
int _vt631 = ((v_rc2) < (vvec_Vec_String_len(&v_right->v_names)));
if (!(_vt631)) break;
{
if (((v_rc2) != (v_ri))) {
int64_t _vt632 = (int64_t)(v_rc2);
if (_vt632 < 0 || _vt632 >= v_right->v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt633 = v_clone_Vec_String(v_right->v_cols.data[_vt632]);
int64_t _vt634 = (int64_t)(v_q);
if (_vt634 < 0 || _vt634 >= _vt633.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt635 = vstr_clone(_vt633.data[_vt634]);
vvec_Vec_String_push(&v_row, _vt635);
_vt635.s = NULL;
vstr_free(&_vt635);
v_drop_Vec_String(&_vt633);
}
v_rc2 += ((int64_t)((int32_t)1));
}
}
vvec_Vec_Vec_String_push(&v_orows, v_row);
v_row.data = NULL;
v_row.len = 0;
v_hits += ((int64_t)((int32_t)1));
v_drop_Vec_String(&v_row);
}
vstr_free(&_vt624);
v_drop_Vec_String(&_vt622);
v_q += ((int64_t)((int32_t)1));
}
}
if (((v_hits) == ((0LL)))) {
v_left__only += ((int64_t)((int32_t)1));
if (v_keep__left) {
VVec_String _vt636 = (VVec_String){0};
VVec_String v_row = _vt636;
_vt636.data = NULL;
_vt636.len = 0;
v_drop_Vec_String(&_vt636);
int64_t v_lc = ((int64_t)((int32_t)0));
while (1) {
int _vt637 = ((v_lc) < (vvec_Vec_String_len(&v_left->v_names)));
if (!(_vt637)) break;
{
int64_t _vt638 = (int64_t)(v_lc);
if (_vt638 < 0 || _vt638 >= v_left->v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt639 = v_clone_Vec_String(v_left->v_cols.data[_vt638]);
int64_t _vt640 = (int64_t)(v_r);
if (_vt640 < 0 || _vt640 >= _vt639.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt641 = vstr_clone(_vt639.data[_vt640]);
vvec_Vec_String_push(&v_row, _vt641);
_vt641.s = NULL;
vstr_free(&_vt641);
v_drop_Vec_String(&_vt639);
v_lc += ((int64_t)((int32_t)1));
}
}
int64_t v_rc3 = ((int64_t)((int32_t)0));
while (1) {
int _vt642 = ((v_rc3) < (vvec_Vec_String_len(&v_right->v_names)));
if (!(_vt642)) break;
{
if (((v_rc3) != (v_ri))) {
VStr _vt643 = vstr_from_bytes("", 0);
vvec_Vec_String_push(&v_row, _vt643);
_vt643.s = NULL;
vstr_free(&_vt643);
}
v_rc3 += ((int64_t)((int32_t)1));
}
}
vvec_Vec_Vec_String_push(&v_orows, v_row);
v_row.data = NULL;
v_row.len = 0;
v_drop_Vec_String(&v_row);
}
} else {
v_matched += v_hits;
}
v_r += ((int64_t)((int32_t)1));
vstr_free(&v_lval);
}
}
int64_t v_right__only = ((int64_t)((int32_t)0));
int64_t v_q2 = ((int64_t)((int32_t)0));
while (1) {
int _vt644 = ((v_q2) < (v_right->v_nrows));
if (!(_vt644)) break;
{
int v_hit = 0;
int64_t v_r3 = ((int64_t)((int32_t)0));
while (1) {
int _vt645 = ((v_r3) < (v_left->v_nrows));
if (!(_vt645)) break;
{
int64_t _vt646 = (int64_t)(v_li);
if (_vt646 < 0 || _vt646 >= v_left->v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt647 = v_clone_Vec_String(v_left->v_cols.data[_vt646]);
int64_t _vt648 = (int64_t)(v_r3);
if (_vt648 < 0 || _vt648 >= _vt647.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt649 = vstr_clone(_vt647.data[_vt648]);
int64_t _vt650 = (int64_t)(v_ri);
if (_vt650 < 0 || _vt650 >= v_right->v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt651 = v_clone_Vec_String(v_right->v_cols.data[_vt650]);
int64_t _vt652 = (int64_t)(v_q2);
if (_vt652 < 0 || _vt652 >= _vt651.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt653 = vstr_clone(_vt651.data[_vt652]);
if (vstr_eq(_vt649, _vt653)) {
v_hit = 1;
}
vstr_free(&_vt653);
v_drop_Vec_String(&_vt651);
vstr_free(&_vt649);
v_drop_Vec_String(&_vt647);
v_r3 += ((int64_t)((int32_t)1));
}
}
if ((!(v_hit))) {
v_right__only += ((int64_t)((int32_t)1));
}
v_q2 += ((int64_t)((int32_t)1));
}
}
VVec_Vec_String _vt654 = (VVec_Vec_String){0};
VVec_Vec_String v_ocols = _vt654;
_vt654.data = NULL;
_vt654.len = 0;
v_drop_Vec_Vec_String(&_vt654);
int64_t v_c2 = ((int64_t)((int32_t)0));
while (1) {
int _vt655 = ((v_c2) < (vvec_Vec_String_len(&v_onames)));
if (!(_vt655)) break;
{
VVec_String _vt656 = (VVec_String){0};
VVec_String v_col = _vt656;
_vt656.data = NULL;
_vt656.len = 0;
v_drop_Vec_String(&_vt656);
int64_t v_r2 = ((int64_t)((int32_t)0));
while (1) {
int _vt657 = ((v_r2) < (vvec_Vec_Vec_String_len(&v_orows)));
if (!(_vt657)) break;
{
int64_t _vt658 = (int64_t)(v_r2);
if (_vt658 < 0 || _vt658 >= v_orows.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt659 = v_clone_Vec_String(v_orows.data[_vt658]);
int64_t _vt660 = (int64_t)(v_c2);
if (_vt660 < 0 || _vt660 >= _vt659.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt661 = vstr_clone(_vt659.data[_vt660]);
vvec_Vec_String_push(&v_col, _vt661);
_vt661.s = NULL;
vstr_free(&_vt661);
v_drop_Vec_String(&_vt659);
v_r2 += ((int64_t)((int32_t)1));
}
}
vvec_Vec_Vec_String_push(&v_ocols, v_col);
v_col.data = NULL;
v_col.len = 0;
v_c2 += ((int64_t)((int32_t)1));
v_drop_Vec_String(&v_col);
}
}
int64_t v_n = vvec_Vec_Vec_String_len(&v_orows);
Vstd_frame__JoinAudit v_audit = (Vstd_frame__JoinAudit){ .v_matched = v_matched, .v_left__only = v_left__only, .v_right__only = v_right__only, .v_left__rows = v_left->v_nrows, .v_right__rows = v_right->v_nrows, .v_out__rows = v_n };
Vstd_frame__DynamicFrame _vt662 = (Vstd_frame__DynamicFrame){ .v_names = v_onames, .v_cols = v_ocols, .v_nrows = v_n };
Vstd_frame__JoinResult _vt663 = (Vstd_frame__JoinResult){ .v_frame = _vt662, .v_audit = v_audit };
VResult_std_frame__JoinResult_String _vt664 = (VResult_std_frame__JoinResult_String){ .tag = 0, .u = { .v0 = { .v___0 = _vt663 } } };
VResult_std_frame__JoinResult_String _vt665 = _vt664;
_vt662.v_names.data = NULL;
_vt662.v_names.len = 0;
_vt662.v_cols.data = NULL;
_vt662.v_cols.len = 0;
v_onames.data = NULL;
v_onames.len = 0;
v_ocols.data = NULL;
v_ocols.len = 0;
_vt663.v_frame.v_names.data = NULL;
_vt663.v_frame.v_names.len = 0;
_vt663.v_frame.v_cols.data = NULL;
_vt663.v_frame.v_cols.len = 0;
switch (_vt664.tag) {
case 0: _vt664.u.v0.v___0.v_frame.v_names.data = NULL;
_vt664.u.v0.v___0.v_frame.v_names.len = 0;
_vt664.u.v0.v___0.v_frame.v_cols.data = NULL;
_vt664.u.v0.v___0.v_frame.v_cols.len = 0;
break;
case 1: _vt664.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_frame__JoinResult_String(&_vt664);
v_drop_std_frame__JoinResult(&_vt663);
v_drop_std_frame__DynamicFrame(&_vt662);
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_Vec_String(&v_orows);
v_drop_Vec_String(&v_onames);
vstr_free(&v_rkey);
vstr_free(&v_lkey);
return _vt665;
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_Vec_String(&v_orows);
v_drop_Vec_String(&v_onames);
vstr_free(&v_rkey);
vstr_free(&v_lkey);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VResult_std_frame__JoinResult_String v_std_frame___frame__join__inner_a4_fn(Vstd_frame__DynamicFrame * v_left, VStr v_lkey, Vstd_frame__DynamicFrame * v_right, VStr v_rkey) {
VResult_std_frame__JoinResult_String _vt666 = v_std_frame___join__core_a5_fn(v_left, v_lkey, v_right, v_rkey, 0);
VResult_std_frame__JoinResult_String _vt667 = _vt666;
v_lkey.s = NULL;
v_rkey.s = NULL;
switch (_vt666.tag) {
case 0: _vt666.u.v0.v___0.v_frame.v_names.data = NULL;
_vt666.u.v0.v___0.v_frame.v_names.len = 0;
_vt666.u.v0.v___0.v_frame.v_cols.data = NULL;
_vt666.u.v0.v___0.v_frame.v_cols.len = 0;
break;
case 1: _vt666.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_frame__JoinResult_String(&_vt666);
vstr_free(&v_rkey);
vstr_free(&v_lkey);
return _vt667;
vstr_free(&v_rkey);
vstr_free(&v_lkey);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VResult_std_frame__JoinResult_String v_std_frame___frame__join__left_a4_fn(Vstd_frame__DynamicFrame * v_left, VStr v_lkey, Vstd_frame__DynamicFrame * v_right, VStr v_rkey) {
VResult_std_frame__JoinResult_String _vt668 = v_std_frame___join__core_a5_fn(v_left, v_lkey, v_right, v_rkey, 1);
VResult_std_frame__JoinResult_String _vt669 = _vt668;
v_lkey.s = NULL;
v_rkey.s = NULL;
switch (_vt668.tag) {
case 0: _vt668.u.v0.v___0.v_frame.v_names.data = NULL;
_vt668.u.v0.v___0.v_frame.v_names.len = 0;
_vt668.u.v0.v___0.v_frame.v_cols.data = NULL;
_vt668.u.v0.v___0.v_frame.v_cols.len = 0;
break;
case 1: _vt668.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_frame__JoinResult_String(&_vt668);
vstr_free(&v_rkey);
vstr_free(&v_lkey);
return _vt669;
vstr_free(&v_rkey);
vstr_free(&v_lkey);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_frame___strcol__of_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_col, int64_t v_n) {
VVec_String _vt670 = (VVec_String){0};
VVec_String v_empty = _vt670;
_vt670.data = NULL;
_vt670.len = 0;
v_drop_Vec_String(&_vt670);
VOption_Vec_String _vt671 = v_std_frame___frame__col_a2_fn(v_f, v_col);
v_col.s = NULL;
VVec_String _vt672 = (VVec_String){0};
if ((_vt671.tag == 0)) {
VVec_String v_v = _vt671.u.v0.v___0;
_vt671.u.v0.v___0.data = NULL;
_vt671.u.v0.v___0.len = 0;
_vt672 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt673;
}
if ((_vt671.tag == 1)) {
_vt672 = v_empty;
v_empty.data = NULL;
v_empty.len = 0;
goto _vt673;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt673:;
VVec_String v_c = _vt672;
_vt672.data = NULL;
_vt672.len = 0;
v_drop_Vec_String(&_vt672);
v_drop_Option_Vec_String(&_vt671);
VVec_String _vt674 = (VVec_String){0};
VVec_String v_out = _vt674;
_vt674.data = NULL;
_vt674.len = 0;
v_drop_Vec_String(&_vt674);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt675 = ((v_i) < (v_n));
if (!(_vt675)) break;
{
if (((v_i) < (vvec_Vec_String_len(&v_c)))) {
int64_t _vt676 = (int64_t)(v_i);
if (_vt676 < 0 || _vt676 >= v_c.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt677 = vstr_clone(v_c.data[_vt676]);
vvec_Vec_String_push(&v_out, _vt677);
_vt677.s = NULL;
vstr_free(&_vt677);
} else {
VStr _vt678 = vstr_from_bytes("", 0);
vvec_Vec_String_push(&v_out, _vt678);
_vt678.s = NULL;
vstr_free(&_vt678);
}
v_i = ((v_i) + ((1LL)));
}
}
VVec_String _vt679 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_String(&v_out);
v_drop_Vec_String(&v_c);
v_drop_Vec_String(&v_empty);
vstr_free(&v_col);
return _vt679;
v_drop_Vec_String(&v_out);
v_drop_Vec_String(&v_c);
v_drop_Vec_String(&v_empty);
vstr_free(&v_col);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_Float64 v_std_frame___numcol__of_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_col, int64_t v_n) {
VVec_String _vt680 = v_std_frame___strcol__of_a3_fn(v_f, v_col, v_n);
VVec_String v_s = _vt680;
v_col.s = NULL;
_vt680.data = NULL;
_vt680.len = 0;
v_drop_Vec_String(&_vt680);
VVec_Float64 _vt681 = (VVec_Float64){0};
VVec_Float64 v_out = _vt681;
_vt681.data = NULL;
_vt681.len = 0;
v_drop_Vec_Float64(&_vt681);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt682 = ((v_i) < (vvec_Vec_String_len(&v_s)));
if (!(_vt682)) break;
{
int64_t _vt683 = (int64_t)(v_i);
if (_vt683 < 0 || _vt683 >= v_s.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt684 = vstr_clone(v_s.data[_vt683]);
VOption_Float64 _vt685 = vstr_parse_float(_vt684);
double _vt686 = (double){0};
if ((_vt685.tag == 0)) {
double v_x = _vt685.u.v0.v___0;
_vt686 = v_x;
goto _vt687;
}
if ((_vt685.tag == 1)) {
_vt686 = ((0.0) / (0.0));
goto _vt687;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt687:;
double v_v = _vt686;
vstr_free(&_vt684);
vvec_Vec_Float64_push(&v_out, v_v);
v_i = ((v_i) + ((1LL)));
}
}
VVec_Float64 _vt688 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_Float64(&v_out);
v_drop_Vec_String(&v_s);
vstr_free(&v_col);
return _vt688;
v_drop_Vec_Float64(&v_out);
v_drop_Vec_String(&v_s);
vstr_free(&v_col);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int v_std_frame___is__nan_a1_fn(double v_x) {
int _vt689 = ((v_x) != (v_x));
return _vt689;
{ fprintf(stderr, "missing return\n"); abort(); }
}

static double v_std_frame___agg__mean_a1_fn(VVec_Float64 v_v) {
double v_sum = 0.0;
int64_t v_n = ((int64_t)((int32_t)0));
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt690 = ((v_i) < (vvec_Vec_Float64_len(&v_v)));
if (!(_vt690)) break;
{
int64_t _vt691 = (int64_t)(v_i);
if (_vt691 < 0 || _vt691 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
if ((!(v_std_frame___is__nan_a1_fn(v_v.data[_vt691])))) {
int64_t _vt692 = (int64_t)(v_i);
if (_vt692 < 0 || _vt692 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_sum = ((v_sum) + (v_v.data[_vt692]));
v_n = ((v_n) + ((1LL)));
}
v_i = ((v_i) + ((1LL)));
}
}
if (((v_n) == ((0LL)))) {
double _vt693 = ((0.0) / (0.0));
v_drop_Vec_Float64(&v_v);
return _vt693;
}
VStr _vt694 = vstr_from_i64(v_n);
VOption_Float64 _vt695 = vstr_parse_float(_vt694);
double _vt696 = (double){0};
if ((_vt695.tag == 0)) {
double v_x = _vt695.u.v0.v___0;
_vt696 = v_x;
goto _vt697;
}
if ((_vt695.tag == 1)) {
_vt696 = 1.0;
goto _vt697;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt697:;
double v_nf = _vt696;
vstr_free(&_vt694);
double _vt698 = ((v_sum) / (v_nf));
v_drop_Vec_Float64(&v_v);
return _vt698;
v_drop_Vec_Float64(&v_v);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static double v_std_frame___agg__sum_a1_fn(VVec_Float64 v_v) {
double v_sum = 0.0;
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt699 = ((v_i) < (vvec_Vec_Float64_len(&v_v)));
if (!(_vt699)) break;
{
int64_t _vt700 = (int64_t)(v_i);
if (_vt700 < 0 || _vt700 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
if ((!(v_std_frame___is__nan_a1_fn(v_v.data[_vt700])))) {
int64_t _vt701 = (int64_t)(v_i);
if (_vt701 < 0 || _vt701 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_sum = ((v_sum) + (v_v.data[_vt701]));
}
v_i = ((v_i) + ((1LL)));
}
}
double _vt702 = v_sum;
v_drop_Vec_Float64(&v_v);
return _vt702;
v_drop_Vec_Float64(&v_v);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static double v_std_frame___agg__min_a1_fn(VVec_Float64 v_v) {
double v_best = ((0.0) / (0.0));
int v_started = 0;
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt703 = ((v_i) < (vvec_Vec_Float64_len(&v_v)));
if (!(_vt703)) break;
{
int64_t _vt704 = (int64_t)(v_i);
if (_vt704 < 0 || _vt704 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
if (v_std_frame___is__nan_a1_fn(v_v.data[_vt704])) {
double _vt705 = ((0.0) / (0.0));
v_drop_Vec_Float64(&v_v);
return _vt705;
}
int _vt706 = 1;
if (((!(v_started))) == 0) {
int64_t _vt707 = (int64_t)(v_i);
if (_vt707 < 0 || _vt707 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt706 = (((v_v.data[_vt707]) < (v_best)));
}
if (_vt706) {
int64_t _vt708 = (int64_t)(v_i);
if (_vt708 < 0 || _vt708 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_best = v_v.data[_vt708];
v_started = 1;
}
v_i = ((v_i) + ((1LL)));
}
}
double _vt709 = v_best;
v_drop_Vec_Float64(&v_v);
return _vt709;
v_drop_Vec_Float64(&v_v);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static double v_std_frame___agg__max_a1_fn(VVec_Float64 v_v) {
double v_best = ((0.0) / (0.0));
int v_started = 0;
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt710 = ((v_i) < (vvec_Vec_Float64_len(&v_v)));
if (!(_vt710)) break;
{
int64_t _vt711 = (int64_t)(v_i);
if (_vt711 < 0 || _vt711 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
if (v_std_frame___is__nan_a1_fn(v_v.data[_vt711])) {
double _vt712 = ((0.0) / (0.0));
v_drop_Vec_Float64(&v_v);
return _vt712;
}
int _vt713 = 1;
if (((!(v_started))) == 0) {
int64_t _vt714 = (int64_t)(v_i);
if (_vt714 < 0 || _vt714 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt713 = (((v_v.data[_vt714]) > (v_best)));
}
if (_vt713) {
int64_t _vt715 = (int64_t)(v_i);
if (_vt715 < 0 || _vt715 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_best = v_v.data[_vt715];
v_started = 1;
}
v_i = ((v_i) + ((1LL)));
}
}
double _vt716 = v_best;
v_drop_Vec_Float64(&v_v);
return _vt716;
v_drop_Vec_Float64(&v_v);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_frame___eval__arith_a4_fn(VVec_Float64 v_a, VVec_Float64 v_b, int64_t v_op, int64_t v_n) {
VVec_String _vt717 = (VVec_String){0};
VVec_String v_out = _vt717;
_vt717.data = NULL;
_vt717.len = 0;
v_drop_Vec_String(&_vt717);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt718 = ((v_i) < (v_n));
if (!(_vt718)) break;
{
int64_t _vt719 = (int64_t)(v_i);
if (_vt719 < 0 || _vt719 >= v_a.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
double v_x = v_a.data[_vt719];
int64_t _vt720 = (int64_t)(v_i);
if (_vt720 < 0 || _vt720 >= v_b.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
double v_y = v_b.data[_vt720];
double v_r = ((0.0) / (0.0));
if (((v_op) == ((0LL)))) {
v_r = ((v_x) + (v_y));
}
if (((v_op) == ((1LL)))) {
v_r = ((v_x) - (v_y));
}
if (((v_op) == ((2LL)))) {
v_r = ((v_x) * (v_y));
}
if (((v_op) == ((3LL)))) {
v_r = ((v_x) / (v_y));
}
VStr _vt721 = vstr_from_f64(v_r);
vvec_Vec_String_push(&v_out, _vt721);
_vt721.s = NULL;
vstr_free(&_vt721);
v_i = ((v_i) + ((1LL)));
}
}
VVec_String _vt722 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_String(&v_out);
v_drop_Vec_Float64(&v_b);
v_drop_Vec_Float64(&v_a);
return _vt722;
v_drop_Vec_String(&v_out);
v_drop_Vec_Float64(&v_b);
v_drop_Vec_Float64(&v_a);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_frame___broadcast_a2_fn(VStr v_s, int64_t v_n) {
VVec_String _vt723 = (VVec_String){0};
VVec_String v_out = _vt723;
_vt723.data = NULL;
_vt723.len = 0;
v_drop_Vec_String(&_vt723);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt724 = ((v_i) < (v_n));
if (!(_vt724)) break;
{
VStr _vt725 = vstr_clone(v_s);
vvec_Vec_String_push(&v_out, _vt725);
_vt725.s = NULL;
vstr_free(&_vt725);
v_i = ((v_i) + ((1LL)));
}
}
VVec_String _vt726 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_String(&v_out);
vstr_free(&v_s);
return _vt726;
v_drop_Vec_String(&v_out);
vstr_free(&v_s);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_frame___lag__col_a3_fn(VVec_String v_v, int64_t v_k, int64_t v_n) {
VVec_String _vt727 = (VVec_String){0};
VVec_String v_out = _vt727;
_vt727.data = NULL;
_vt727.len = 0;
v_drop_Vec_String(&_vt727);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt728 = ((v_i) < (v_n));
if (!(_vt728)) break;
{
int64_t v_src = ((v_i) - (v_k));
int _vt729 = 1;
if ((((v_src) < ((0LL)))) == 0) {
_vt729 = (((v_src) >= (vvec_Vec_String_len(&v_v))));
}
if (_vt729) {
VStr _vt730 = vstr_from_bytes("", 0);
vvec_Vec_String_push(&v_out, _vt730);
_vt730.s = NULL;
vstr_free(&_vt730);
} else {
int64_t _vt731 = (int64_t)(v_src);
if (_vt731 < 0 || _vt731 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt732 = vstr_clone(v_v.data[_vt731]);
vvec_Vec_String_push(&v_out, _vt732);
_vt732.s = NULL;
vstr_free(&_vt732);
}
v_i = ((v_i) + ((1LL)));
}
}
VVec_String _vt733 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_String(&v_out);
v_drop_Vec_String(&v_v);
return _vt733;
v_drop_Vec_String(&v_out);
v_drop_Vec_String(&v_v);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_frame___lead__col_a3_fn(VVec_String v_v, int64_t v_k, int64_t v_n) {
VVec_String _vt734 = (VVec_String){0};
VVec_String v_out = _vt734;
_vt734.data = NULL;
_vt734.len = 0;
v_drop_Vec_String(&_vt734);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt735 = ((v_i) < (v_n));
if (!(_vt735)) break;
{
int64_t v_src = ((v_i) + (v_k));
int _vt736 = 1;
if ((((v_src) < ((0LL)))) == 0) {
_vt736 = (((v_src) >= (vvec_Vec_String_len(&v_v))));
}
if (_vt736) {
VStr _vt737 = vstr_from_bytes("", 0);
vvec_Vec_String_push(&v_out, _vt737);
_vt737.s = NULL;
vstr_free(&_vt737);
} else {
int64_t _vt738 = (int64_t)(v_src);
if (_vt738 < 0 || _vt738 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt739 = vstr_clone(v_v.data[_vt738]);
vvec_Vec_String_push(&v_out, _vt739);
_vt739.s = NULL;
vstr_free(&_vt739);
}
v_i = ((v_i) + ((1LL)));
}
}
VVec_String _vt740 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_String(&v_out);
v_drop_Vec_String(&v_v);
return _vt740;
v_drop_Vec_String(&v_out);
v_drop_Vec_String(&v_v);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_frame___rownum__col_a1_fn(int64_t v_n) {
VVec_String _vt741 = (VVec_String){0};
VVec_String v_out = _vt741;
_vt741.data = NULL;
_vt741.len = 0;
v_drop_Vec_String(&_vt741);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt742 = ((v_i) < (v_n));
if (!(_vt742)) break;
{
VStr _vt743 = vstr_from_i64(((v_i) + (((int64_t)((int32_t)1)))));
vvec_Vec_String_push(&v_out, _vt743);
_vt743.s = NULL;
vstr_free(&_vt743);
v_i = ((v_i) + ((1LL)));
}
}
VVec_String _vt744 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_String(&v_out);
return _vt744;
v_drop_Vec_String(&v_out);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_frame___cumsum__col_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_col, int64_t v_n) {
VVec_Float64 _vt745 = v_std_frame___numcol__of_a3_fn(v_f, v_col, v_n);
VVec_Float64 v_v = _vt745;
v_col.s = NULL;
_vt745.data = NULL;
_vt745.len = 0;
v_drop_Vec_Float64(&_vt745);
VVec_String _vt746 = (VVec_String){0};
VVec_String v_out = _vt746;
_vt746.data = NULL;
_vt746.len = 0;
v_drop_Vec_String(&_vt746);
double v_acc = 0.0;
int v_bad = 0;
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt747 = ((v_i) < (v_n));
if (!(_vt747)) break;
{
int _vt748 = 1;
if ((v_bad) == 0) {
int64_t _vt749 = (int64_t)(v_i);
if (_vt749 < 0 || _vt749 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt748 = (v_std_frame___is__nan_a1_fn(v_v.data[_vt749]));
}
if (_vt748) {
v_bad = 1;
VStr _vt750 = vstr_from_f64(((0.0) / (0.0)));
vvec_Vec_String_push(&v_out, _vt750);
_vt750.s = NULL;
vstr_free(&_vt750);
} else {
int64_t _vt751 = (int64_t)(v_i);
if (_vt751 < 0 || _vt751 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_acc = ((v_acc) + (v_v.data[_vt751]));
VStr _vt752 = vstr_from_f64(v_acc);
vvec_Vec_String_push(&v_out, _vt752);
_vt752.s = NULL;
vstr_free(&_vt752);
}
v_i = ((v_i) + ((1LL)));
}
}
VVec_String _vt753 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_String(&v_out);
v_drop_Vec_Float64(&v_v);
vstr_free(&v_col);
return _vt753;
v_drop_Vec_String(&v_out);
v_drop_Vec_Float64(&v_v);
vstr_free(&v_col);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_frame___rank__col_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_col, int64_t v_n) {
VVec_Float64 _vt754 = v_std_frame___numcol__of_a3_fn(v_f, v_col, v_n);
VVec_Float64 v_v = _vt754;
v_col.s = NULL;
_vt754.data = NULL;
_vt754.len = 0;
v_drop_Vec_Float64(&_vt754);
VVec_Float64 _vt755 = v_clone_Vec_Float64(v_v);
VVec_Int64 _vt756 = vvec_Vec_Float64_order(&_vt755);
VVec_Int64 v_ord = _vt756;
_vt756.data = NULL;
_vt756.len = 0;
v_drop_Vec_Int64(&_vt756);
v_drop_Vec_Float64(&_vt755);
VVec_Float64 _vt757 = (VVec_Float64){0};
VVec_Float64 v_ranks = _vt757;
_vt757.data = NULL;
_vt757.len = 0;
v_drop_Vec_Float64(&_vt757);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt758 = ((v_i) < (v_n));
if (!(_vt758)) break;
{
vvec_Vec_Float64_push(&v_ranks, 0.0);
v_i = ((v_i) + ((1LL)));
}
}
int64_t v_a = ((int64_t)((int32_t)0));
while (1) {
int _vt759 = ((v_a) < (v_n));
if (!(_vt759)) break;
{
int64_t v_b = v_a;
while (1) {
int _vt760 = 0;
if ((((((v_b) + (((int64_t)((int32_t)1))))) < (v_n))) == 1) {
int64_t _vt761 = (int64_t)(v_b);
if (_vt761 < 0 || _vt761 >= v_ord.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt762 = (int64_t)(v_ord.data[_vt761]);
if (_vt762 < 0 || _vt762 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt760 = ((!(v_std_frame___is__nan_a1_fn(v_v.data[_vt762]))));
}
int _vt763 = 0;
if ((_vt760) == 1) {
int64_t _vt764 = (int64_t)(((v_b) + (((int64_t)((int32_t)1)))));
if (_vt764 < 0 || _vt764 >= v_ord.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt765 = (int64_t)(v_ord.data[_vt764]);
if (_vt765 < 0 || _vt765 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt763 = ((!(v_std_frame___is__nan_a1_fn(v_v.data[_vt765]))));
}
int _vt766 = 0;
if ((_vt763) == 1) {
int64_t _vt767 = (int64_t)(v_b);
if (_vt767 < 0 || _vt767 >= v_ord.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt768 = (int64_t)(v_ord.data[_vt767]);
if (_vt768 < 0 || _vt768 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt769 = (int64_t)(((v_b) + (((int64_t)((int32_t)1)))));
if (_vt769 < 0 || _vt769 >= v_ord.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt770 = (int64_t)(v_ord.data[_vt769]);
if (_vt770 < 0 || _vt770 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt766 = (((v_v.data[_vt768]) == (v_v.data[_vt770])));
}
int _vt771 = _vt766;
if (!(_vt771)) break;
{
v_b = ((v_b) + ((1LL)));
}
}
int64_t _vt772 = (int64_t)(v_a);
if (_vt772 < 0 || _vt772 >= v_ord.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt773 = (int64_t)(v_ord.data[_vt772]);
if (_vt773 < 0 || _vt773 >= v_v.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
if (v_std_frame___is__nan_a1_fn(v_v.data[_vt773])) {
int64_t v_q = v_a;
while (1) {
int _vt774 = ((v_q) < (v_n));
if (!(_vt774)) break;
{
int64_t _vt775 = (int64_t)(v_q);
if (_vt775 < 0 || _vt775 >= v_ord.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt776 = (int64_t)(v_ord.data[_vt775]);
if (_vt776 < 0 || _vt776 >= v_ranks.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_ranks.data[_vt776] = ((0.0) / (0.0));
v_q = ((v_q) + ((1LL)));
}
}
v_a = v_n;
} else {
double v_avg = ((((((double)(((v_a) + (((int64_t)((int32_t)1))))))) + (((double)(((v_b) + (((int64_t)((int32_t)1))))))))) / (2.0));
int64_t v_q = v_a;
while (1) {
int _vt777 = ((v_q) <= (v_b));
if (!(_vt777)) break;
{
int64_t _vt778 = (int64_t)(v_q);
if (_vt778 < 0 || _vt778 >= v_ord.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt779 = (int64_t)(v_ord.data[_vt778]);
if (_vt779 < 0 || _vt779 >= v_ranks.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
v_ranks.data[_vt779] = v_avg;
v_q = ((v_q) + ((1LL)));
}
}
v_a = ((v_b) + ((1LL)));
}
0;
}
}
VVec_String _vt780 = (VVec_String){0};
VVec_String v_out = _vt780;
_vt780.data = NULL;
_vt780.len = 0;
v_drop_Vec_String(&_vt780);
int64_t v_i2 = ((int64_t)((int32_t)0));
while (1) {
int _vt781 = ((v_i2) < (v_n));
if (!(_vt781)) break;
{
int64_t _vt782 = (int64_t)(v_i2);
if (_vt782 < 0 || _vt782 >= v_ranks.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt783 = vstr_from_f64(v_ranks.data[_vt782]);
vvec_Vec_String_push(&v_out, _vt783);
_vt783.s = NULL;
vstr_free(&_vt783);
v_i2 = ((v_i2) + ((1LL)));
}
}
VVec_String _vt784 = v_out;
v_out.data = NULL;
v_out.len = 0;
v_drop_Vec_String(&v_out);
v_drop_Vec_Float64(&v_ranks);
v_drop_Vec_Int64(&v_ord);
v_drop_Vec_Float64(&v_v);
vstr_free(&v_col);
return _vt784;
v_drop_Vec_String(&v_out);
v_drop_Vec_Float64(&v_ranks);
v_drop_Vec_Int64(&v_ord);
v_drop_Vec_Float64(&v_v);
vstr_free(&v_col);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_frame___eval__colexpr_a3_fn(Vstd_frame__DynamicFrame * v_f, Vstd_frame__ColExpr v_e, int64_t v_n) {
VVec_String _vt785 = (VVec_String){0};
if ((v_e.tag == 0)) {
VStr v_c = v_e.u.v0.v___0;
v_e.u.v0.v___0.s = NULL;
VVec_String _vt787 = v_std_frame___strcol__of_a3_fn(v_f, v_c, v_n);
_vt785 = _vt787;
v_c.s = NULL;
_vt787.data = NULL;
_vt787.len = 0;
vstr_free(&v_c);
v_drop_Vec_String(&_vt787);
goto _vt786;
}
if ((v_e.tag == 1)) {
VStr v_s = v_e.u.v1.v___0;
v_e.u.v1.v___0.s = NULL;
VVec_String _vt788 = v_std_frame___broadcast_a2_fn(v_s, v_n);
_vt785 = _vt788;
v_s.s = NULL;
_vt788.data = NULL;
_vt788.len = 0;
vstr_free(&v_s);
v_drop_Vec_String(&_vt788);
goto _vt786;
}
if ((v_e.tag == 2)) {
VStr _vt789 = vstr_from_i64(v_n);
VVec_String _vt790 = v_std_frame___broadcast_a2_fn(_vt789, v_n);
_vt785 = _vt790;
_vt789.s = NULL;
_vt790.data = NULL;
_vt790.len = 0;
v_drop_Vec_String(&_vt790);
vstr_free(&_vt789);
goto _vt786;
}
if ((v_e.tag == 3)) {
VStr v_a = v_e.u.v3.v___0;
v_e.u.v3.v___0.s = NULL;
VStr v_b = v_e.u.v3.v___1;
v_e.u.v3.v___1.s = NULL;
VVec_Float64 _vt791 = v_std_frame___numcol__of_a3_fn(v_f, v_a, v_n);
VVec_Float64 _vt792 = v_std_frame___numcol__of_a3_fn(v_f, v_b, v_n);
VVec_String _vt793 = v_std_frame___eval__arith_a4_fn(_vt791, _vt792, (0LL), v_n);
_vt785 = _vt793;
_vt791.data = NULL;
_vt791.len = 0;
_vt792.data = NULL;
_vt792.len = 0;
v_a.s = NULL;
v_b.s = NULL;
_vt793.data = NULL;
_vt793.len = 0;
vstr_free(&v_b);
vstr_free(&v_a);
v_drop_Vec_String(&_vt793);
v_drop_Vec_Float64(&_vt792);
v_drop_Vec_Float64(&_vt791);
goto _vt786;
}
if ((v_e.tag == 4)) {
VStr v_a = v_e.u.v4.v___0;
v_e.u.v4.v___0.s = NULL;
VStr v_b = v_e.u.v4.v___1;
v_e.u.v4.v___1.s = NULL;
VVec_Float64 _vt794 = v_std_frame___numcol__of_a3_fn(v_f, v_a, v_n);
VVec_Float64 _vt795 = v_std_frame___numcol__of_a3_fn(v_f, v_b, v_n);
VVec_String _vt796 = v_std_frame___eval__arith_a4_fn(_vt794, _vt795, (1LL), v_n);
_vt785 = _vt796;
_vt794.data = NULL;
_vt794.len = 0;
_vt795.data = NULL;
_vt795.len = 0;
v_a.s = NULL;
v_b.s = NULL;
_vt796.data = NULL;
_vt796.len = 0;
vstr_free(&v_b);
vstr_free(&v_a);
v_drop_Vec_String(&_vt796);
v_drop_Vec_Float64(&_vt795);
v_drop_Vec_Float64(&_vt794);
goto _vt786;
}
if ((v_e.tag == 5)) {
VStr v_a = v_e.u.v5.v___0;
v_e.u.v5.v___0.s = NULL;
VStr v_b = v_e.u.v5.v___1;
v_e.u.v5.v___1.s = NULL;
VVec_Float64 _vt797 = v_std_frame___numcol__of_a3_fn(v_f, v_a, v_n);
VVec_Float64 _vt798 = v_std_frame___numcol__of_a3_fn(v_f, v_b, v_n);
VVec_String _vt799 = v_std_frame___eval__arith_a4_fn(_vt797, _vt798, (2LL), v_n);
_vt785 = _vt799;
_vt797.data = NULL;
_vt797.len = 0;
_vt798.data = NULL;
_vt798.len = 0;
v_a.s = NULL;
v_b.s = NULL;
_vt799.data = NULL;
_vt799.len = 0;
vstr_free(&v_b);
vstr_free(&v_a);
v_drop_Vec_String(&_vt799);
v_drop_Vec_Float64(&_vt798);
v_drop_Vec_Float64(&_vt797);
goto _vt786;
}
if ((v_e.tag == 6)) {
VStr v_a = v_e.u.v6.v___0;
v_e.u.v6.v___0.s = NULL;
VStr v_b = v_e.u.v6.v___1;
v_e.u.v6.v___1.s = NULL;
VVec_Float64 _vt800 = v_std_frame___numcol__of_a3_fn(v_f, v_a, v_n);
VVec_Float64 _vt801 = v_std_frame___numcol__of_a3_fn(v_f, v_b, v_n);
VVec_String _vt802 = v_std_frame___eval__arith_a4_fn(_vt800, _vt801, (3LL), v_n);
_vt785 = _vt802;
_vt800.data = NULL;
_vt800.len = 0;
_vt801.data = NULL;
_vt801.len = 0;
v_a.s = NULL;
v_b.s = NULL;
_vt802.data = NULL;
_vt802.len = 0;
vstr_free(&v_b);
vstr_free(&v_a);
v_drop_Vec_String(&_vt802);
v_drop_Vec_Float64(&_vt801);
v_drop_Vec_Float64(&_vt800);
goto _vt786;
}
if ((v_e.tag == 7)) {
VStr v_c = v_e.u.v7.v___0;
v_e.u.v7.v___0.s = NULL;
VVec_Float64 _vt803 = v_std_frame___numcol__of_a3_fn(v_f, v_c, v_n);
VStr _vt804 = vstr_from_f64(v_std_frame___agg__mean_a1_fn(_vt803));
VVec_String _vt805 = v_std_frame___broadcast_a2_fn(_vt804, v_n);
_vt785 = _vt805;
_vt804.s = NULL;
v_c.s = NULL;
_vt803.data = NULL;
_vt803.len = 0;
_vt805.data = NULL;
_vt805.len = 0;
vstr_free(&v_c);
v_drop_Vec_String(&_vt805);
vstr_free(&_vt804);
v_drop_Vec_Float64(&_vt803);
goto _vt786;
}
if ((v_e.tag == 8)) {
VStr v_c = v_e.u.v8.v___0;
v_e.u.v8.v___0.s = NULL;
VVec_Float64 _vt806 = v_std_frame___numcol__of_a3_fn(v_f, v_c, v_n);
VStr _vt807 = vstr_from_f64(v_std_frame___agg__sum_a1_fn(_vt806));
VVec_String _vt808 = v_std_frame___broadcast_a2_fn(_vt807, v_n);
_vt785 = _vt808;
_vt807.s = NULL;
v_c.s = NULL;
_vt806.data = NULL;
_vt806.len = 0;
_vt808.data = NULL;
_vt808.len = 0;
vstr_free(&v_c);
v_drop_Vec_String(&_vt808);
vstr_free(&_vt807);
v_drop_Vec_Float64(&_vt806);
goto _vt786;
}
if ((v_e.tag == 9)) {
VStr v_c = v_e.u.v9.v___0;
v_e.u.v9.v___0.s = NULL;
VVec_Float64 _vt809 = v_std_frame___numcol__of_a3_fn(v_f, v_c, v_n);
VStr _vt810 = vstr_from_f64(v_std_frame___agg__min_a1_fn(_vt809));
VVec_String _vt811 = v_std_frame___broadcast_a2_fn(_vt810, v_n);
_vt785 = _vt811;
_vt810.s = NULL;
v_c.s = NULL;
_vt809.data = NULL;
_vt809.len = 0;
_vt811.data = NULL;
_vt811.len = 0;
vstr_free(&v_c);
v_drop_Vec_String(&_vt811);
vstr_free(&_vt810);
v_drop_Vec_Float64(&_vt809);
goto _vt786;
}
if ((v_e.tag == 10)) {
VStr v_c = v_e.u.v10.v___0;
v_e.u.v10.v___0.s = NULL;
VVec_Float64 _vt812 = v_std_frame___numcol__of_a3_fn(v_f, v_c, v_n);
VStr _vt813 = vstr_from_f64(v_std_frame___agg__max_a1_fn(_vt812));
VVec_String _vt814 = v_std_frame___broadcast_a2_fn(_vt813, v_n);
_vt785 = _vt814;
_vt813.s = NULL;
v_c.s = NULL;
_vt812.data = NULL;
_vt812.len = 0;
_vt814.data = NULL;
_vt814.len = 0;
vstr_free(&v_c);
v_drop_Vec_String(&_vt814);
vstr_free(&_vt813);
v_drop_Vec_Float64(&_vt812);
goto _vt786;
}
if ((v_e.tag == 11)) {
VStr v_c = v_e.u.v11.v___0;
v_e.u.v11.v___0.s = NULL;
int64_t v_k = v_e.u.v11.v___1;
VVec_String _vt815 = v_std_frame___strcol__of_a3_fn(v_f, v_c, v_n);
VVec_String _vt816 = v_std_frame___lag__col_a3_fn(_vt815, v_k, v_n);
_vt785 = _vt816;
_vt815.data = NULL;
_vt815.len = 0;
v_c.s = NULL;
_vt816.data = NULL;
_vt816.len = 0;
vstr_free(&v_c);
v_drop_Vec_String(&_vt816);
v_drop_Vec_String(&_vt815);
goto _vt786;
}
if ((v_e.tag == 12)) {
VStr v_c = v_e.u.v12.v___0;
v_e.u.v12.v___0.s = NULL;
int64_t v_k = v_e.u.v12.v___1;
VVec_String _vt817 = v_std_frame___strcol__of_a3_fn(v_f, v_c, v_n);
VVec_String _vt818 = v_std_frame___lead__col_a3_fn(_vt817, v_k, v_n);
_vt785 = _vt818;
_vt817.data = NULL;
_vt817.len = 0;
v_c.s = NULL;
_vt818.data = NULL;
_vt818.len = 0;
vstr_free(&v_c);
v_drop_Vec_String(&_vt818);
v_drop_Vec_String(&_vt817);
goto _vt786;
}
if ((v_e.tag == 13)) {
VVec_String _vt819 = v_std_frame___rownum__col_a1_fn(v_n);
_vt785 = _vt819;
_vt819.data = NULL;
_vt819.len = 0;
v_drop_Vec_String(&_vt819);
goto _vt786;
}
if ((v_e.tag == 14)) {
VStr v_c = v_e.u.v14.v___0;
v_e.u.v14.v___0.s = NULL;
VVec_String _vt820 = v_std_frame___cumsum__col_a3_fn(v_f, v_c, v_n);
_vt785 = _vt820;
v_c.s = NULL;
_vt820.data = NULL;
_vt820.len = 0;
vstr_free(&v_c);
v_drop_Vec_String(&_vt820);
goto _vt786;
}
if ((v_e.tag == 15)) {
VStr v_c = v_e.u.v15.v___0;
v_e.u.v15.v___0.s = NULL;
VVec_String _vt821 = v_std_frame___rank__col_a3_fn(v_f, v_c, v_n);
_vt785 = _vt821;
v_c.s = NULL;
_vt821.data = NULL;
_vt821.len = 0;
vstr_free(&v_c);
v_drop_Vec_String(&_vt821);
goto _vt786;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt786:;
VVec_String _vt822 = _vt785;
_vt785.data = NULL;
_vt785.len = 0;
v_drop_Vec_String(&_vt785);
v_drop_std_frame__ColExpr(&v_e);
return _vt822;
v_drop_std_frame__ColExpr(&v_e);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__mutate_a3_fn(Vstd_frame__DynamicFrame v_f, VStr v_name, Vstd_frame__ColExpr v_e) {
int64_t v_n = v_f.v_nrows;
VVec_String _vt823 = v_std_frame___eval__colexpr_a3_fn(&(v_f), v_e, v_n);
VVec_String v_newcol = _vt823;
switch (v_e.tag) {
case 0: v_e.u.v0.v___0.s = NULL;
break;
case 1: v_e.u.v1.v___0.s = NULL;
break;
case 3: v_e.u.v3.v___0.s = NULL;
v_e.u.v3.v___1.s = NULL;
break;
case 4: v_e.u.v4.v___0.s = NULL;
v_e.u.v4.v___1.s = NULL;
break;
case 5: v_e.u.v5.v___0.s = NULL;
v_e.u.v5.v___1.s = NULL;
break;
case 6: v_e.u.v6.v___0.s = NULL;
v_e.u.v6.v___1.s = NULL;
break;
case 7: v_e.u.v7.v___0.s = NULL;
break;
case 8: v_e.u.v8.v___0.s = NULL;
break;
case 9: v_e.u.v9.v___0.s = NULL;
break;
case 10: v_e.u.v10.v___0.s = NULL;
break;
case 11: v_e.u.v11.v___0.s = NULL;
break;
case 12: v_e.u.v12.v___0.s = NULL;
break;
case 14: v_e.u.v14.v___0.s = NULL;
break;
case 15: v_e.u.v15.v___0.s = NULL;
break;
default: break;
}
_vt823.data = NULL;
_vt823.len = 0;
v_drop_Vec_String(&_vt823);
VVec_String _vt824 = (VVec_String){0};
VVec_String v_onames = _vt824;
_vt824.data = NULL;
_vt824.len = 0;
v_drop_Vec_String(&_vt824);
VVec_Vec_String _vt825 = (VVec_Vec_String){0};
VVec_Vec_String v_ocols = _vt825;
_vt825.data = NULL;
_vt825.len = 0;
v_drop_Vec_Vec_String(&_vt825);
int v_replaced = 0;
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt826 = ((v_i) < (vvec_Vec_String_len(&v_f.v_names)));
if (!(_vt826)) break;
{
int64_t _vt827 = (int64_t)(v_i);
if (_vt827 < 0 || _vt827 >= v_f.v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt828 = vstr_clone(v_f.v_names.data[_vt827]);
if (vstr_eq(_vt828, v_name)) {
int64_t _vt829 = (int64_t)(v_i);
if (_vt829 < 0 || _vt829 >= v_f.v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt830 = vstr_clone(v_f.v_names.data[_vt829]);
vvec_Vec_String_push(&v_onames, _vt830);
_vt830.s = NULL;
vstr_free(&_vt830);
VVec_String _vt831 = v_clone_Vec_String(v_newcol);
vvec_Vec_Vec_String_push(&v_ocols, _vt831);
_vt831.data = NULL;
_vt831.len = 0;
v_drop_Vec_String(&_vt831);
v_replaced = 1;
} else {
int64_t _vt832 = (int64_t)(v_i);
if (_vt832 < 0 || _vt832 >= v_f.v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt833 = vstr_clone(v_f.v_names.data[_vt832]);
vvec_Vec_String_push(&v_onames, _vt833);
_vt833.s = NULL;
vstr_free(&_vt833);
int64_t _vt834 = (int64_t)(v_i);
if (_vt834 < 0 || _vt834 >= v_f.v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt835 = v_clone_Vec_String(v_f.v_cols.data[_vt834]);
vvec_Vec_Vec_String_push(&v_ocols, _vt835);
_vt835.data = NULL;
_vt835.len = 0;
v_drop_Vec_String(&_vt835);
}
vstr_free(&_vt828);
v_i = ((v_i) + ((1LL)));
}
}
if ((!(v_replaced))) {
vvec_Vec_String_push(&v_onames, v_name);
v_name.s = NULL;
vvec_Vec_Vec_String_push(&v_ocols, v_newcol);
v_newcol.data = NULL;
v_newcol.len = 0;
}
Vstd_frame__DynamicFrame _vt836 = (Vstd_frame__DynamicFrame){ .v_names = v_onames, .v_cols = v_ocols, .v_nrows = v_n };
Vstd_frame__DynamicFrame _vt837 = _vt836;
v_onames.data = NULL;
v_onames.len = 0;
v_ocols.data = NULL;
v_ocols.len = 0;
_vt836.v_names.data = NULL;
_vt836.v_names.len = 0;
_vt836.v_cols.data = NULL;
_vt836.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt836);
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_String(&v_newcol);
v_drop_std_frame__ColExpr(&v_e);
vstr_free(&v_name);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt837;
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_String(&v_newcol);
v_drop_std_frame__ColExpr(&v_e);
vstr_free(&v_name);
v_drop_std_frame__DynamicFrame(&v_f);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__summarise_a3_fn(Vstd_frame__DynamicFrame v_f, VStr v_name, Vstd_frame__ColExpr v_e) {
int64_t v_n = v_f.v_nrows;
if (((v_n) == ((0LL)))) {
VVec_String _vt838 = (VVec_String){0};
VVec_String v_ec = _vt838;
_vt838.data = NULL;
_vt838.len = 0;
v_drop_Vec_String(&_vt838);
VVec_String _vt839 = (VVec_String){ .data = (VStr*)valloc_or_abort((size_t)1 * sizeof(VStr)), .len = 1, .cap = 1 };
VStr _vt840 = vstr_clone(v_name);
_vt839.data[0] = _vt840;
_vt840.s = NULL;
VVec_Vec_String _vt841 = (VVec_Vec_String){ .data = (VVec_String*)valloc_or_abort((size_t)1 * sizeof(VVec_String)), .len = 1, .cap = 1 };
_vt841.data[0] = v_ec;
v_ec.data = NULL;
v_ec.len = 0;
Vstd_frame__DynamicFrame _vt842 = (Vstd_frame__DynamicFrame){ .v_names = _vt839, .v_cols = _vt841, .v_nrows = ((int64_t)((int32_t)0)) };
Vstd_frame__DynamicFrame _vt843 = _vt842;
_vt839.data = NULL;
_vt839.len = 0;
_vt841.data = NULL;
_vt841.len = 0;
_vt842.v_names.data = NULL;
_vt842.v_names.len = 0;
_vt842.v_cols.data = NULL;
_vt842.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt842);
v_drop_Vec_Vec_String(&_vt841);
vstr_free(&_vt840);
v_drop_Vec_String(&_vt839);
v_drop_Vec_String(&v_ec);
v_drop_std_frame__ColExpr(&v_e);
vstr_free(&v_name);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt843;
v_drop_Vec_String(&v_ec);
}
VVec_String _vt844 = v_std_frame___eval__colexpr_a3_fn(&(v_f), v_e, v_n);
VVec_String v_col = _vt844;
switch (v_e.tag) {
case 0: v_e.u.v0.v___0.s = NULL;
break;
case 1: v_e.u.v1.v___0.s = NULL;
break;
case 3: v_e.u.v3.v___0.s = NULL;
v_e.u.v3.v___1.s = NULL;
break;
case 4: v_e.u.v4.v___0.s = NULL;
v_e.u.v4.v___1.s = NULL;
break;
case 5: v_e.u.v5.v___0.s = NULL;
v_e.u.v5.v___1.s = NULL;
break;
case 6: v_e.u.v6.v___0.s = NULL;
v_e.u.v6.v___1.s = NULL;
break;
case 7: v_e.u.v7.v___0.s = NULL;
break;
case 8: v_e.u.v8.v___0.s = NULL;
break;
case 9: v_e.u.v9.v___0.s = NULL;
break;
case 10: v_e.u.v10.v___0.s = NULL;
break;
case 11: v_e.u.v11.v___0.s = NULL;
break;
case 12: v_e.u.v12.v___0.s = NULL;
break;
case 14: v_e.u.v14.v___0.s = NULL;
break;
case 15: v_e.u.v15.v___0.s = NULL;
break;
default: break;
}
_vt844.data = NULL;
_vt844.len = 0;
v_drop_Vec_String(&_vt844);
VVec_String _vt845 = (VVec_String){ .data = (VStr*)valloc_or_abort((size_t)1 * sizeof(VStr)), .len = 1, .cap = 1 };
_vt845.data[0] = v_name;
v_name.s = NULL;
VVec_Vec_String _vt846 = (VVec_Vec_String){ .data = (VVec_String*)valloc_or_abort((size_t)1 * sizeof(VVec_String)), .len = 1, .cap = 1 };
VVec_String _vt847 = (VVec_String){ .data = (VStr*)valloc_or_abort((size_t)1 * sizeof(VStr)), .len = 1, .cap = 1 };
int64_t _vt848 = (int64_t)(((int64_t)((int32_t)0)));
if (_vt848 < 0 || _vt848 >= v_col.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt849 = vstr_clone(v_col.data[_vt848]);
_vt847.data[0] = _vt849;
_vt849.s = NULL;
_vt846.data[0] = _vt847;
_vt847.data = NULL;
_vt847.len = 0;
Vstd_frame__DynamicFrame _vt850 = (Vstd_frame__DynamicFrame){ .v_names = _vt845, .v_cols = _vt846, .v_nrows = ((int64_t)((int32_t)1)) };
Vstd_frame__DynamicFrame _vt851 = _vt850;
_vt845.data = NULL;
_vt845.len = 0;
_vt846.data = NULL;
_vt846.len = 0;
_vt850.v_names.data = NULL;
_vt850.v_names.len = 0;
_vt850.v_cols.data = NULL;
_vt850.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt850);
vstr_free(&_vt849);
v_drop_Vec_String(&_vt847);
v_drop_Vec_Vec_String(&_vt846);
v_drop_Vec_String(&_vt845);
v_drop_Vec_String(&v_col);
v_drop_std_frame__ColExpr(&v_e);
vstr_free(&v_name);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt851;
v_drop_Vec_String(&v_col);
v_drop_std_frame__ColExpr(&v_e);
vstr_free(&v_name);
v_drop_std_frame__DynamicFrame(&v_f);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__arrange_a3_fn(Vstd_frame__DynamicFrame v_f, VStr v_col, int v_asc) {
VVec_String _vt852 = (VVec_String){0};
VVec_String v_empty = _vt852;
_vt852.data = NULL;
_vt852.len = 0;
v_drop_Vec_String(&_vt852);
VOption_Vec_String _vt853 = v_std_frame___frame__col_a2_fn(&(v_f), v_col);
v_col.s = NULL;
VVec_String _vt854 = (VVec_String){0};
if ((_vt853.tag == 0)) {
VVec_String v_v = _vt853.u.v0.v___0;
_vt853.u.v0.v___0.data = NULL;
_vt853.u.v0.v___0.len = 0;
_vt854 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt855;
}
if ((_vt853.tag == 1)) {
_vt854 = v_empty;
v_empty.data = NULL;
v_empty.len = 0;
goto _vt855;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt855:;
VVec_String v_key = _vt854;
_vt854.data = NULL;
_vt854.len = 0;
v_drop_Vec_String(&_vt854);
v_drop_Option_Vec_String(&_vt853);
int v_missing = ((vvec_Vec_String_len(&v_key)) == ((0LL)));
if (v_missing) {
VVec_String _vt856 = v_clone_Vec_String(v_f.v_names);
VVec_Vec_String _vt857 = v_clone_Vec_Vec_String(v_f.v_cols);
Vstd_frame__DynamicFrame _vt858 = (Vstd_frame__DynamicFrame){ .v_names = _vt856, .v_cols = _vt857, .v_nrows = v_f.v_nrows };
Vstd_frame__DynamicFrame _vt859 = _vt858;
_vt856.data = NULL;
_vt856.len = 0;
_vt857.data = NULL;
_vt857.len = 0;
_vt858.v_names.data = NULL;
_vt858.v_names.len = 0;
_vt858.v_cols.data = NULL;
_vt858.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt858);
v_drop_Vec_Vec_String(&_vt857);
v_drop_Vec_String(&_vt856);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
vstr_free(&v_col);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt859;
}
int v_all__num = 1;
VVec_Float64 _vt860 = (VVec_Float64){0};
VVec_Float64 v_nums = _vt860;
_vt860.data = NULL;
_vt860.len = 0;
v_drop_Vec_Float64(&_vt860);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt861 = ((v_i) < (vvec_Vec_String_len(&v_key)));
if (!(_vt861)) break;
{
int64_t _vt862 = (int64_t)(v_i);
if (_vt862 < 0 || _vt862 >= v_key.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt863 = vstr_clone(v_key.data[_vt862]);
VOption_Float64 _vt864 = vstr_parse_float(_vt863);
double _vt865 = (double){0};
if ((_vt864.tag == 0)) {
double v_x = _vt864.u.v0.v___0;
_vt865 = v_x;
goto _vt866;
}
if ((_vt864.tag == 1)) {
_vt865 = ((0.0) / (0.0));
goto _vt866;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt866:;
double v_p = _vt865;
vstr_free(&_vt863);
if (v_std_frame___is__nan_a1_fn(v_p)) {
v_all__num = 0;
}
vvec_Vec_Float64_push(&v_nums, v_p);
v_i = ((v_i) + ((1LL)));
}
}
VVec_Int64 _vt867 = (VVec_Int64){0};
VVec_Int64 v_ord = _vt867;
_vt867.data = NULL;
_vt867.len = 0;
v_drop_Vec_Int64(&_vt867);
if (v_all__num) {
VVec_Int64 _vt868 = vvec_Vec_Float64_order(&v_nums);
VVec_Int64 _vt869 = _vt868;
_vt868.data = NULL;
_vt868.len = 0;
v_drop_Vec_Int64(&_vt868);
v_drop_Vec_Int64(&v_ord);
v_ord = _vt869;
} else {
VVec_String _vt870 = v_clone_Vec_String(v_key);
VVec_Int64 _vt871 = vvec_Vec_String_order(&_vt870);
VVec_Int64 _vt872 = _vt871;
_vt871.data = NULL;
_vt871.len = 0;
v_drop_Vec_Int64(&_vt871);
v_drop_Vec_String(&_vt870);
v_drop_Vec_Int64(&v_ord);
v_ord = _vt872;
}
if ((!(v_asc))) {
VVec_Int64 _vt873 = (VVec_Int64){0};
VVec_Int64 v_rev = _vt873;
_vt873.data = NULL;
_vt873.len = 0;
v_drop_Vec_Int64(&_vt873);
int64_t v_k = ((vvec_Vec_Int64_len(&v_ord)) - (((int64_t)((int32_t)1))));
while (1) {
int _vt874 = ((v_k) >= ((0LL)));
if (!(_vt874)) break;
{
int64_t _vt875 = (int64_t)(v_k);
if (_vt875 < 0 || _vt875 >= v_ord.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
vvec_Vec_Int64_push(&v_rev, v_ord.data[_vt875]);
v_k = ((v_k) - ((1LL)));
}
}
VVec_Int64 _vt876 = v_rev;
v_rev.data = NULL;
v_rev.len = 0;
v_drop_Vec_Int64(&v_ord);
v_ord = _vt876;
v_drop_Vec_Int64(&v_rev);
}
VVec_String _vt877 = (VVec_String){0};
VVec_String v_onames = _vt877;
_vt877.data = NULL;
_vt877.len = 0;
v_drop_Vec_String(&_vt877);
VVec_Vec_String _vt878 = (VVec_Vec_String){0};
VVec_Vec_String v_ocols = _vt878;
_vt878.data = NULL;
_vt878.len = 0;
v_drop_Vec_Vec_String(&_vt878);
int64_t v_c = ((int64_t)((int32_t)0));
while (1) {
int _vt879 = ((v_c) < (vvec_Vec_String_len(&v_f.v_names)));
if (!(_vt879)) break;
{
int64_t _vt880 = (int64_t)(v_c);
if (_vt880 < 0 || _vt880 >= v_f.v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt881 = vstr_clone(v_f.v_names.data[_vt880]);
vvec_Vec_String_push(&v_onames, _vt881);
_vt881.s = NULL;
vstr_free(&_vt881);
VVec_String _vt882 = (VVec_String){0};
VVec_String v_ncol = _vt882;
_vt882.data = NULL;
_vt882.len = 0;
v_drop_Vec_String(&_vt882);
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt883 = ((v_r) < (vvec_Vec_Int64_len(&v_ord)));
if (!(_vt883)) break;
{
int64_t _vt884 = (int64_t)(v_c);
if (_vt884 < 0 || _vt884 >= v_f.v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt885 = v_clone_Vec_String(v_f.v_cols.data[_vt884]);
int64_t _vt886 = (int64_t)(v_r);
if (_vt886 < 0 || _vt886 >= v_ord.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt887 = (int64_t)(v_ord.data[_vt886]);
if (_vt887 < 0 || _vt887 >= _vt885.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt888 = vstr_clone(_vt885.data[_vt887]);
vvec_Vec_String_push(&v_ncol, _vt888);
_vt888.s = NULL;
vstr_free(&_vt888);
v_drop_Vec_String(&_vt885);
v_r = ((v_r) + ((1LL)));
}
}
vvec_Vec_Vec_String_push(&v_ocols, v_ncol);
v_ncol.data = NULL;
v_ncol.len = 0;
v_c = ((v_c) + ((1LL)));
v_drop_Vec_String(&v_ncol);
}
}
Vstd_frame__DynamicFrame _vt889 = (Vstd_frame__DynamicFrame){ .v_names = v_onames, .v_cols = v_ocols, .v_nrows = v_f.v_nrows };
Vstd_frame__DynamicFrame _vt890 = _vt889;
v_onames.data = NULL;
v_onames.len = 0;
v_ocols.data = NULL;
v_ocols.len = 0;
_vt889.v_names.data = NULL;
_vt889.v_names.len = 0;
_vt889.v_cols.data = NULL;
_vt889.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt889);
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_Int64(&v_ord);
v_drop_Vec_Float64(&v_nums);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
vstr_free(&v_col);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt890;
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_Int64(&v_ord);
v_drop_Vec_Float64(&v_nums);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
vstr_free(&v_col);
v_drop_std_frame__DynamicFrame(&v_f);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__drop__na_a2_fn(Vstd_frame__DynamicFrame v_f, VStr v_col) {
VVec_String _vt891 = (VVec_String){0};
VVec_String v_empty = _vt891;
_vt891.data = NULL;
_vt891.len = 0;
v_drop_Vec_String(&_vt891);
VOption_Vec_String _vt892 = v_std_frame___frame__col_a2_fn(&(v_f), v_col);
v_col.s = NULL;
VVec_String _vt893 = (VVec_String){0};
if ((_vt892.tag == 0)) {
VVec_String v_v = _vt892.u.v0.v___0;
_vt892.u.v0.v___0.data = NULL;
_vt892.u.v0.v___0.len = 0;
_vt893 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt894;
}
if ((_vt892.tag == 1)) {
_vt893 = v_empty;
v_empty.data = NULL;
v_empty.len = 0;
goto _vt894;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt894:;
VVec_String v_key = _vt893;
_vt893.data = NULL;
_vt893.len = 0;
v_drop_Vec_String(&_vt893);
v_drop_Option_Vec_String(&_vt892);
if (((vvec_Vec_String_len(&v_key)) == ((0LL)))) {
VVec_String _vt895 = v_clone_Vec_String(v_f.v_names);
VVec_Vec_String _vt896 = v_clone_Vec_Vec_String(v_f.v_cols);
Vstd_frame__DynamicFrame _vt897 = (Vstd_frame__DynamicFrame){ .v_names = _vt895, .v_cols = _vt896, .v_nrows = v_f.v_nrows };
Vstd_frame__DynamicFrame _vt898 = _vt897;
_vt895.data = NULL;
_vt895.len = 0;
_vt896.data = NULL;
_vt896.len = 0;
_vt897.v_names.data = NULL;
_vt897.v_names.len = 0;
_vt897.v_cols.data = NULL;
_vt897.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt897);
v_drop_Vec_Vec_String(&_vt896);
v_drop_Vec_String(&_vt895);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
vstr_free(&v_col);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt898;
}
VVec_Int64 _vt899 = (VVec_Int64){0};
VVec_Int64 v_keep = _vt899;
_vt899.data = NULL;
_vt899.len = 0;
v_drop_Vec_Int64(&_vt899);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt900 = ((v_i) < (v_f.v_nrows));
if (!(_vt900)) break;
{
int64_t _vt901 = (int64_t)(v_i);
if (_vt901 < 0 || _vt901 >= v_key.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt902 = vstr_clone(v_key.data[_vt901]);
VStr _vt903 = vstr_clone(_vt902);
VStr v_kc = _vt903;
_vt903.s = NULL;
vstr_free(&_vt903);
vstr_free(&_vt902);
if ((!(v_std_csv___is__na_a1_fn(&(v_kc))))) {
vvec_Vec_Int64_push(&v_keep, v_i);
}
v_i = ((v_i) + ((1LL)));
vstr_free(&v_kc);
}
}
VVec_Vec_String _vt904 = (VVec_Vec_String){0};
VVec_Vec_String v_ocols = _vt904;
_vt904.data = NULL;
_vt904.len = 0;
v_drop_Vec_Vec_String(&_vt904);
int64_t v_c = ((int64_t)((int32_t)0));
while (1) {
int _vt905 = ((v_c) < (vvec_Vec_String_len(&v_f.v_names)));
if (!(_vt905)) break;
{
VVec_String _vt906 = (VVec_String){0};
VVec_String v_ncol = _vt906;
_vt906.data = NULL;
_vt906.len = 0;
v_drop_Vec_String(&_vt906);
int64_t v_k = ((int64_t)((int32_t)0));
while (1) {
int _vt907 = ((v_k) < (vvec_Vec_Int64_len(&v_keep)));
if (!(_vt907)) break;
{
int64_t _vt908 = (int64_t)(v_c);
if (_vt908 < 0 || _vt908 >= v_f.v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt909 = v_clone_Vec_String(v_f.v_cols.data[_vt908]);
int64_t _vt910 = (int64_t)(v_k);
if (_vt910 < 0 || _vt910 >= v_keep.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt911 = (int64_t)(v_keep.data[_vt910]);
if (_vt911 < 0 || _vt911 >= _vt909.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt912 = vstr_clone(_vt909.data[_vt911]);
VStr _vt913 = vstr_clone(_vt912);
vvec_Vec_String_push(&v_ncol, _vt913);
_vt913.s = NULL;
vstr_free(&_vt913);
vstr_free(&_vt912);
v_drop_Vec_String(&_vt909);
v_k = ((v_k) + ((1LL)));
}
}
vvec_Vec_Vec_String_push(&v_ocols, v_ncol);
v_ncol.data = NULL;
v_ncol.len = 0;
v_c = ((v_c) + ((1LL)));
v_drop_Vec_String(&v_ncol);
}
}
VVec_String _vt914 = v_clone_Vec_String(v_f.v_names);
Vstd_frame__DynamicFrame _vt915 = (Vstd_frame__DynamicFrame){ .v_names = _vt914, .v_cols = v_ocols, .v_nrows = vvec_Vec_Int64_len(&v_keep) };
Vstd_frame__DynamicFrame _vt916 = _vt915;
_vt914.data = NULL;
_vt914.len = 0;
v_ocols.data = NULL;
v_ocols.len = 0;
_vt915.v_names.data = NULL;
_vt915.v_names.len = 0;
_vt915.v_cols.data = NULL;
_vt915.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt915);
v_drop_Vec_String(&_vt914);
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_Int64(&v_keep);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
vstr_free(&v_col);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt916;
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_Int64(&v_keep);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
vstr_free(&v_col);
v_drop_std_frame__DynamicFrame(&v_f);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__fill__na_a3_fn(Vstd_frame__DynamicFrame v_f, VStr v_col, VStr v_fill) {
VVec_Vec_String _vt917 = (VVec_Vec_String){0};
VVec_Vec_String v_ocols = _vt917;
_vt917.data = NULL;
_vt917.len = 0;
v_drop_Vec_Vec_String(&_vt917);
int64_t v_c = ((int64_t)((int32_t)0));
while (1) {
int _vt918 = ((v_c) < (vvec_Vec_String_len(&v_f.v_names)));
if (!(_vt918)) break;
{
VVec_String _vt919 = (VVec_String){0};
VVec_String v_ncol = _vt919;
_vt919.data = NULL;
_vt919.len = 0;
v_drop_Vec_String(&_vt919);
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt920 = ((v_r) < (v_f.v_nrows));
if (!(_vt920)) break;
{
int64_t _vt921 = (int64_t)(v_c);
if (_vt921 < 0 || _vt921 >= v_f.v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt922 = v_clone_Vec_String(v_f.v_cols.data[_vt921]);
int64_t _vt923 = (int64_t)(v_r);
if (_vt923 < 0 || _vt923 >= _vt922.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt924 = vstr_clone(_vt922.data[_vt923]);
VStr _vt925 = vstr_clone(_vt924);
VStr v_cell = _vt925;
_vt925.s = NULL;
vstr_free(&_vt925);
vstr_free(&_vt924);
v_drop_Vec_String(&_vt922);
int64_t _vt926 = (int64_t)(v_c);
if (_vt926 < 0 || _vt926 >= v_f.v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt927 = vstr_clone(v_f.v_names.data[_vt926]);
int _vt928 = 0;
if ((vstr_eq(_vt927, v_col)) == 1) {
_vt928 = (v_std_csv___is__na_a1_fn(&(v_cell)));
}
if (_vt928) {
VStr _vt929 = vstr_clone(v_fill);
vvec_Vec_String_push(&v_ncol, _vt929);
_vt929.s = NULL;
vstr_free(&_vt929);
} else {
vvec_Vec_String_push(&v_ncol, v_cell);
v_cell.s = NULL;
}
vstr_free(&_vt927);
v_r = ((v_r) + ((1LL)));
vstr_free(&v_cell);
}
}
vvec_Vec_Vec_String_push(&v_ocols, v_ncol);
v_ncol.data = NULL;
v_ncol.len = 0;
v_c = ((v_c) + ((1LL)));
v_drop_Vec_String(&v_ncol);
}
}
VVec_String _vt930 = v_clone_Vec_String(v_f.v_names);
Vstd_frame__DynamicFrame _vt931 = (Vstd_frame__DynamicFrame){ .v_names = _vt930, .v_cols = v_ocols, .v_nrows = v_f.v_nrows };
Vstd_frame__DynamicFrame _vt932 = _vt931;
_vt930.data = NULL;
_vt930.len = 0;
v_ocols.data = NULL;
v_ocols.len = 0;
_vt931.v_names.data = NULL;
_vt931.v_names.len = 0;
_vt931.v_cols.data = NULL;
_vt931.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt931);
v_drop_Vec_String(&_vt930);
v_drop_Vec_Vec_String(&v_ocols);
vstr_free(&v_fill);
vstr_free(&v_col);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt932;
v_drop_Vec_Vec_String(&v_ocols);
vstr_free(&v_fill);
vstr_free(&v_col);
v_drop_std_frame__DynamicFrame(&v_f);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_std_frame___frame__describe_a2_fn(Vstd_frame__DynamicFrame * v_f, VStr v_col) {
VVec_String _vt933 = (VVec_String){0};
VVec_String v_empty = _vt933;
_vt933.data = NULL;
_vt933.len = 0;
v_drop_Vec_String(&_vt933);
VOption_Vec_String _vt934 = v_std_frame___frame__col_a2_fn(v_f, v_col);
v_col.s = NULL;
VVec_String _vt935 = (VVec_String){0};
if ((_vt934.tag == 0)) {
VVec_String v_v = _vt934.u.v0.v___0;
_vt934.u.v0.v___0.data = NULL;
_vt934.u.v0.v___0.len = 0;
_vt935 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt936;
}
if ((_vt934.tag == 1)) {
_vt935 = v_empty;
v_empty.data = NULL;
v_empty.len = 0;
goto _vt936;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt936:;
VVec_String v_key = _vt935;
_vt935.data = NULL;
_vt935.len = 0;
v_drop_Vec_String(&_vt935);
v_drop_Option_Vec_String(&_vt934);
int64_t v_n = ((int64_t)((int32_t)0));
double v_sum = 0.0;
double v_mn = ((0.0) / (0.0));
double v_mx = ((0.0) / (0.0));
int v_started = 0;
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt937 = ((v_i) < (vvec_Vec_String_len(&v_key)));
if (!(_vt937)) break;
{
int64_t _vt938 = (int64_t)(v_i);
if (_vt938 < 0 || _vt938 >= v_key.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt939 = vstr_clone(v_key.data[_vt938]);
VOption_Float64 _vt940 = vstr_parse_float(_vt939);
double _vt941 = (double){0};
if ((_vt940.tag == 0)) {
double v_x = _vt940.u.v0.v___0;
_vt941 = v_x;
goto _vt942;
}
if ((_vt940.tag == 1)) {
_vt941 = ((0.0) / (0.0));
goto _vt942;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt942:;
double v_v = _vt941;
vstr_free(&_vt939);
if (((v_v) == (v_v))) {
v_n = ((v_n) + ((1LL)));
v_sum = ((v_sum) + (v_v));
int _vt943 = 1;
if (((!(v_started))) == 0) {
_vt943 = (((v_v) < (v_mn)));
}
if (_vt943) {
v_mn = v_v;
}
int _vt944 = 1;
if (((!(v_started))) == 0) {
_vt944 = (((v_v) > (v_mx)));
}
if (_vt944) {
v_mx = v_v;
}
v_started = 1;
}
v_i = ((v_i) + ((1LL)));
}
}
double _vt945;
if (((v_n) > ((0LL)))) {
_vt945 = ((v_sum) / (((double)(v_n))));
} else {
_vt945 = ((0.0) / (0.0));
}
double v_mean = _vt945;
VStr _vt946 = vstr_from_bytes("n=", 2);
VStr _vt947 = vstr_from_i64(v_n);
VStr _vt948 = vstr_concat(_vt946, _vt947);
VStr _vt949 = vstr_from_bytes(" mean=", 6);
VStr _vt950 = vstr_concat(_vt948, _vt949);
VStr _vt951 = vstr_from_f64(v_mean);
VStr _vt952 = vstr_concat(_vt950, _vt951);
VStr _vt953 = vstr_from_bytes(" min=", 5);
VStr _vt954 = vstr_concat(_vt952, _vt953);
VStr _vt955 = vstr_from_f64(v_mn);
VStr _vt956 = vstr_concat(_vt954, _vt955);
VStr _vt957 = vstr_from_bytes(" max=", 5);
VStr _vt958 = vstr_concat(_vt956, _vt957);
VStr _vt959 = vstr_from_f64(v_mx);
VStr _vt960 = vstr_concat(_vt958, _vt959);
VStr _vt961 = _vt960;
_vt960.s = NULL;
vstr_free(&_vt960);
vstr_free(&_vt959);
vstr_free(&_vt958);
vstr_free(&_vt957);
vstr_free(&_vt956);
vstr_free(&_vt955);
vstr_free(&_vt954);
vstr_free(&_vt953);
vstr_free(&_vt952);
vstr_free(&_vt951);
vstr_free(&_vt950);
vstr_free(&_vt949);
vstr_free(&_vt948);
vstr_free(&_vt947);
vstr_free(&_vt946);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
vstr_free(&v_col);
return _vt961;
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
vstr_free(&v_col);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__cut_a4_fn(Vstd_frame__DynamicFrame v_f, VStr v_src, VStr v_name, VVec_Float64 v_breaks) {
int64_t v_n = v_f.v_nrows;
VVec_String _vt962 = (VVec_String){0};
VVec_String v_empty = _vt962;
_vt962.data = NULL;
_vt962.len = 0;
v_drop_Vec_String(&_vt962);
VOption_Vec_String _vt963 = v_std_frame___frame__col_a2_fn(&(v_f), v_src);
v_src.s = NULL;
VVec_String _vt964 = (VVec_String){0};
if ((_vt963.tag == 0)) {
VVec_String v_v = _vt963.u.v0.v___0;
_vt963.u.v0.v___0.data = NULL;
_vt963.u.v0.v___0.len = 0;
_vt964 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt965;
}
if ((_vt963.tag == 1)) {
_vt964 = v_empty;
v_empty.data = NULL;
v_empty.len = 0;
goto _vt965;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt965:;
VVec_String v_key = _vt964;
_vt964.data = NULL;
_vt964.len = 0;
v_drop_Vec_String(&_vt964);
v_drop_Option_Vec_String(&_vt963);
VVec_String _vt966 = (VVec_String){0};
VVec_String v_bincol = _vt966;
_vt966.data = NULL;
_vt966.len = 0;
v_drop_Vec_String(&_vt966);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt967 = ((v_i) < (v_n));
if (!(_vt967)) break;
{
double _vt968;
if (((v_i) < (vvec_Vec_String_len(&v_key)))) {
int64_t _vt969 = (int64_t)(v_i);
if (_vt969 < 0 || _vt969 >= v_key.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt970 = vstr_clone(v_key.data[_vt969]);
VOption_Float64 _vt971 = vstr_parse_float(_vt970);
double _vt972 = (double){0};
if ((_vt971.tag == 0)) {
double v_x = _vt971.u.v0.v___0;
_vt972 = v_x;
goto _vt973;
}
if ((_vt971.tag == 1)) {
_vt972 = ((0.0) / (0.0));
goto _vt973;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt973:;
_vt968 = _vt972;
vstr_free(&_vt970);
} else {
_vt968 = ((0.0) / (0.0));
}
double v_v = _vt968;
if (((v_v) != (v_v))) {
VStr _vt974 = vstr_from_bytes("", 0);
vvec_Vec_String_push(&v_bincol, _vt974);
_vt974.s = NULL;
vstr_free(&_vt974);
} else {
int64_t v_b = ((int64_t)((int32_t)0));
int v_placed = 0;
while (1) {
int _vt975 = ((((v_b) + (((int64_t)((int32_t)1))))) < (vvec_Vec_Float64_len(&v_breaks)));
if (!(_vt975)) break;
{
int64_t _vt976 = (int64_t)(v_b);
if (_vt976 < 0 || _vt976 >= v_breaks.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int _vt977 = 0;
if ((((v_v) >= (v_breaks.data[_vt976]))) == 1) {
int64_t _vt978 = (int64_t)(((v_b) + (((int64_t)((int32_t)1)))));
if (_vt978 < 0 || _vt978 >= v_breaks.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt977 = (((v_v) < (v_breaks.data[_vt978])));
}
if (_vt977) {
VStr _vt979 = vstr_from_i64(v_b);
vvec_Vec_String_push(&v_bincol, _vt979);
_vt979.s = NULL;
vstr_free(&_vt979);
v_placed = 1;
}
v_b = ((v_b) + ((1LL)));
}
}
if ((!(v_placed))) {
int _vt980 = 0;
if ((((vvec_Vec_Float64_len(&v_breaks)) > ((0LL)))) == 1) {
int64_t _vt981 = (int64_t)(((vvec_Vec_Float64_len(&v_breaks)) - (((int64_t)((int32_t)1)))));
if (_vt981 < 0 || _vt981 >= v_breaks.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
_vt980 = (((v_v) >= (v_breaks.data[_vt981])));
}
if (_vt980) {
VStr _vt982 = vstr_from_i64(((vvec_Vec_Float64_len(&v_breaks)) - (((int64_t)((int32_t)1)))));
vvec_Vec_String_push(&v_bincol, _vt982);
_vt982.s = NULL;
vstr_free(&_vt982);
} else {
VStr _vt983 = vstr_from_i64(((int64_t)((int32_t)0)));
vvec_Vec_String_push(&v_bincol, _vt983);
_vt983.s = NULL;
vstr_free(&_vt983);
}
0;
}
}
v_i = ((v_i) + ((1LL)));
}
}
VVec_String _vt984 = v_clone_Vec_String(v_f.v_names);
VVec_String v_onames = _vt984;
_vt984.data = NULL;
_vt984.len = 0;
v_drop_Vec_String(&_vt984);
VVec_Vec_String _vt985 = v_clone_Vec_Vec_String(v_f.v_cols);
VVec_Vec_String v_ocols = _vt985;
_vt985.data = NULL;
_vt985.len = 0;
v_drop_Vec_Vec_String(&_vt985);
vvec_Vec_String_push(&v_onames, v_name);
v_name.s = NULL;
vvec_Vec_Vec_String_push(&v_ocols, v_bincol);
v_bincol.data = NULL;
v_bincol.len = 0;
Vstd_frame__DynamicFrame _vt986 = (Vstd_frame__DynamicFrame){ .v_names = v_onames, .v_cols = v_ocols, .v_nrows = v_n };
Vstd_frame__DynamicFrame _vt987 = _vt986;
v_onames.data = NULL;
v_onames.len = 0;
v_ocols.data = NULL;
v_ocols.len = 0;
_vt986.v_names.data = NULL;
_vt986.v_names.len = 0;
_vt986.v_cols.data = NULL;
_vt986.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt986);
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_String(&v_bincol);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
v_drop_Vec_Float64(&v_breaks);
vstr_free(&v_name);
vstr_free(&v_src);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt987;
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_String(&v_bincol);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
v_drop_Vec_Float64(&v_breaks);
vstr_free(&v_name);
vstr_free(&v_src);
v_drop_std_frame__DynamicFrame(&v_f);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__crosstab_a3_fn(Vstd_frame__DynamicFrame * v_f, VStr v_a, VStr v_b) {
VVec_String _vt988 = (VVec_String){0};
VVec_String v_empty = _vt988;
_vt988.data = NULL;
_vt988.len = 0;
v_drop_Vec_String(&_vt988);
VStr _vt989 = vstr_clone(v_a);
VOption_Vec_String _vt990 = v_std_frame___frame__col_a2_fn(v_f, _vt989);
_vt989.s = NULL;
VVec_String _vt991 = (VVec_String){0};
if ((_vt990.tag == 0)) {
VVec_String v_v = _vt990.u.v0.v___0;
_vt990.u.v0.v___0.data = NULL;
_vt990.u.v0.v___0.len = 0;
_vt991 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt992;
}
if ((_vt990.tag == 1)) {
VVec_String _vt993 = v_clone_Vec_String(v_empty);
_vt991 = _vt993;
_vt993.data = NULL;
_vt993.len = 0;
v_drop_Vec_String(&_vt993);
goto _vt992;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt992:;
VVec_String v_ca = _vt991;
_vt991.data = NULL;
_vt991.len = 0;
v_drop_Vec_String(&_vt991);
v_drop_Option_Vec_String(&_vt990);
vstr_free(&_vt989);
VStr _vt994 = vstr_clone(v_b);
VOption_Vec_String _vt995 = v_std_frame___frame__col_a2_fn(v_f, _vt994);
_vt994.s = NULL;
VVec_String _vt996 = (VVec_String){0};
if ((_vt995.tag == 0)) {
VVec_String v_v = _vt995.u.v0.v___0;
_vt995.u.v0.v___0.data = NULL;
_vt995.u.v0.v___0.len = 0;
_vt996 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt997;
}
if ((_vt995.tag == 1)) {
_vt996 = v_empty;
v_empty.data = NULL;
v_empty.len = 0;
goto _vt997;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt997:;
VVec_String v_cb = _vt996;
_vt996.data = NULL;
_vt996.len = 0;
v_drop_Vec_String(&_vt996);
v_drop_Option_Vec_String(&_vt995);
vstr_free(&_vt994);
VVec_String _vt998 = (VVec_String){0};
VVec_String v_la = _vt998;
_vt998.data = NULL;
_vt998.len = 0;
v_drop_Vec_String(&_vt998);
VVec_String _vt999 = (VVec_String){0};
VVec_String v_lb = _vt999;
_vt999.data = NULL;
_vt999.len = 0;
v_drop_Vec_String(&_vt999);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt1000 = 0;
if ((((v_i) < (vvec_Vec_String_len(&v_ca)))) == 1) {
_vt1000 = (((v_i) < (vvec_Vec_String_len(&v_cb))));
}
int _vt1001 = _vt1000;
if (!(_vt1001)) break;
{
int v_fa = 0;
int64_t v_k = ((int64_t)((int32_t)0));
while (1) {
int _vt1002 = ((v_k) < (vvec_Vec_String_len(&v_la)));
if (!(_vt1002)) break;
{
int64_t _vt1003 = (int64_t)(v_k);
if (_vt1003 < 0 || _vt1003 >= v_la.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1004 = vstr_clone(v_la.data[_vt1003]);
int64_t _vt1005 = (int64_t)(v_i);
if (_vt1005 < 0 || _vt1005 >= v_ca.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1006 = vstr_clone(v_ca.data[_vt1005]);
if (vstr_eq(_vt1004, _vt1006)) {
v_fa = 1;
}
vstr_free(&_vt1006);
vstr_free(&_vt1004);
v_k = ((v_k) + ((1LL)));
}
}
if ((!(v_fa))) {
int64_t _vt1007 = (int64_t)(v_i);
if (_vt1007 < 0 || _vt1007 >= v_ca.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1008 = vstr_clone(v_ca.data[_vt1007]);
VStr _vt1009 = vstr_clone(_vt1008);
vvec_Vec_String_push(&v_la, _vt1009);
_vt1009.s = NULL;
vstr_free(&_vt1009);
vstr_free(&_vt1008);
}
int v_fb = 0;
int64_t v_j = ((int64_t)((int32_t)0));
while (1) {
int _vt1010 = ((v_j) < (vvec_Vec_String_len(&v_lb)));
if (!(_vt1010)) break;
{
int64_t _vt1011 = (int64_t)(v_j);
if (_vt1011 < 0 || _vt1011 >= v_lb.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1012 = vstr_clone(v_lb.data[_vt1011]);
int64_t _vt1013 = (int64_t)(v_i);
if (_vt1013 < 0 || _vt1013 >= v_cb.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1014 = vstr_clone(v_cb.data[_vt1013]);
if (vstr_eq(_vt1012, _vt1014)) {
v_fb = 1;
}
vstr_free(&_vt1014);
vstr_free(&_vt1012);
v_j = ((v_j) + ((1LL)));
}
}
if ((!(v_fb))) {
int64_t _vt1015 = (int64_t)(v_i);
if (_vt1015 < 0 || _vt1015 >= v_cb.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1016 = vstr_clone(v_cb.data[_vt1015]);
VStr _vt1017 = vstr_clone(_vt1016);
vvec_Vec_String_push(&v_lb, _vt1017);
_vt1017.s = NULL;
vstr_free(&_vt1017);
vstr_free(&_vt1016);
}
v_i = ((v_i) + ((1LL)));
}
}
VVec_String _vt1018 = (VVec_String){ .data = (VStr*)valloc_or_abort((size_t)1 * sizeof(VStr)), .len = 1, .cap = 1 };
VStr _vt1019 = vstr_clone(v_a);
_vt1018.data[0] = _vt1019;
_vt1019.s = NULL;
VVec_String v_names = _vt1018;
_vt1018.data = NULL;
_vt1018.len = 0;
vstr_free(&_vt1019);
v_drop_Vec_String(&_vt1018);
int64_t v_j = ((int64_t)((int32_t)0));
while (1) {
int _vt1020 = ((v_j) < (vvec_Vec_String_len(&v_lb)));
if (!(_vt1020)) break;
{
int64_t _vt1021 = (int64_t)(v_j);
if (_vt1021 < 0 || _vt1021 >= v_lb.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1022 = vstr_clone(v_lb.data[_vt1021]);
VStr _vt1023 = vstr_clone(_vt1022);
vvec_Vec_String_push(&v_names, _vt1023);
_vt1023.s = NULL;
vstr_free(&_vt1023);
vstr_free(&_vt1022);
v_j = ((v_j) + ((1LL)));
}
}
VVec_Vec_String _vt1024 = (VVec_Vec_String){0};
VVec_Vec_String v_rows__a = _vt1024;
_vt1024.data = NULL;
_vt1024.len = 0;
v_drop_Vec_Vec_String(&_vt1024);
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt1025 = ((v_r) < (vvec_Vec_String_len(&v_la)));
if (!(_vt1025)) break;
{
VVec_String _vt1026 = (VVec_String){ .data = (VStr*)valloc_or_abort((size_t)1 * sizeof(VStr)), .len = 1, .cap = 1 };
int64_t _vt1027 = (int64_t)(v_r);
if (_vt1027 < 0 || _vt1027 >= v_la.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1028 = vstr_clone(v_la.data[_vt1027]);
VStr _vt1029 = vstr_clone(_vt1028);
_vt1026.data[0] = _vt1029;
_vt1029.s = NULL;
VVec_String v_row = _vt1026;
_vt1026.data = NULL;
_vt1026.len = 0;
vstr_free(&_vt1029);
vstr_free(&_vt1028);
v_drop_Vec_String(&_vt1026);
int64_t v_c = ((int64_t)((int32_t)0));
while (1) {
int _vt1030 = ((v_c) < (vvec_Vec_String_len(&v_lb)));
if (!(_vt1030)) break;
{
int64_t v_cnt = ((int64_t)((int32_t)0));
int64_t v_k2 = ((int64_t)((int32_t)0));
while (1) {
int _vt1031 = 0;
if ((((v_k2) < (vvec_Vec_String_len(&v_ca)))) == 1) {
_vt1031 = (((v_k2) < (vvec_Vec_String_len(&v_cb))));
}
int _vt1032 = _vt1031;
if (!(_vt1032)) break;
{
int64_t _vt1033 = (int64_t)(v_k2);
if (_vt1033 < 0 || _vt1033 >= v_ca.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1034 = vstr_clone(v_ca.data[_vt1033]);
int64_t _vt1035 = (int64_t)(v_r);
if (_vt1035 < 0 || _vt1035 >= v_la.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1036 = vstr_clone(v_la.data[_vt1035]);
int _vt1037 = 0;
if ((vstr_eq(_vt1034, _vt1036)) == 1) {
int64_t _vt1038 = (int64_t)(v_k2);
if (_vt1038 < 0 || _vt1038 >= v_cb.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1039 = vstr_clone(v_cb.data[_vt1038]);
int64_t _vt1040 = (int64_t)(v_c);
if (_vt1040 < 0 || _vt1040 >= v_lb.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1041 = vstr_clone(v_lb.data[_vt1040]);
_vt1037 = (vstr_eq(_vt1039, _vt1041));
vstr_free(&_vt1041);
vstr_free(&_vt1039);
}
if (_vt1037) {
v_cnt = ((v_cnt) + ((1LL)));
}
vstr_free(&_vt1036);
vstr_free(&_vt1034);
v_k2 = ((v_k2) + ((1LL)));
}
}
VStr _vt1042 = vstr_from_i64(v_cnt);
vvec_Vec_String_push(&v_row, _vt1042);
_vt1042.s = NULL;
vstr_free(&_vt1042);
v_c = ((v_c) + ((1LL)));
}
}
vvec_Vec_Vec_String_push(&v_rows__a, v_row);
v_row.data = NULL;
v_row.len = 0;
v_r = ((v_r) + ((1LL)));
v_drop_Vec_String(&v_row);
}
}
VVec_Vec_String _vt1043 = (VVec_Vec_String){0};
VVec_Vec_String v_cols = _vt1043;
_vt1043.data = NULL;
_vt1043.len = 0;
v_drop_Vec_Vec_String(&_vt1043);
int64_t v_cc = ((int64_t)((int32_t)0));
while (1) {
int _vt1044 = ((v_cc) < (vvec_Vec_String_len(&v_names)));
if (!(_vt1044)) break;
{
VVec_String _vt1045 = (VVec_String){0};
VVec_String v_col = _vt1045;
_vt1045.data = NULL;
_vt1045.len = 0;
v_drop_Vec_String(&_vt1045);
int64_t v_rr = ((int64_t)((int32_t)0));
while (1) {
int _vt1046 = ((v_rr) < (vvec_Vec_Vec_String_len(&v_rows__a)));
if (!(_vt1046)) break;
{
int64_t _vt1047 = (int64_t)(v_rr);
if (_vt1047 < 0 || _vt1047 >= v_rows__a.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1048 = v_clone_Vec_String(v_rows__a.data[_vt1047]);
int64_t _vt1049 = (int64_t)(v_cc);
if (_vt1049 < 0 || _vt1049 >= _vt1048.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1050 = vstr_clone(_vt1048.data[_vt1049]);
VStr _vt1051 = vstr_clone(_vt1050);
vvec_Vec_String_push(&v_col, _vt1051);
_vt1051.s = NULL;
vstr_free(&_vt1051);
vstr_free(&_vt1050);
v_drop_Vec_String(&_vt1048);
v_rr = ((v_rr) + ((1LL)));
}
}
vvec_Vec_Vec_String_push(&v_cols, v_col);
v_col.data = NULL;
v_col.len = 0;
v_cc = ((v_cc) + ((1LL)));
v_drop_Vec_String(&v_col);
}
}
Vstd_frame__DynamicFrame _vt1052 = (Vstd_frame__DynamicFrame){ .v_names = v_names, .v_cols = v_cols, .v_nrows = vvec_Vec_String_len(&v_la) };
Vstd_frame__DynamicFrame _vt1053 = _vt1052;
v_names.data = NULL;
v_names.len = 0;
v_cols.data = NULL;
v_cols.len = 0;
_vt1052.v_names.data = NULL;
_vt1052.v_names.len = 0;
_vt1052.v_cols.data = NULL;
_vt1052.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt1052);
v_drop_Vec_Vec_String(&v_cols);
v_drop_Vec_Vec_String(&v_rows__a);
v_drop_Vec_String(&v_names);
v_drop_Vec_String(&v_lb);
v_drop_Vec_String(&v_la);
v_drop_Vec_String(&v_cb);
v_drop_Vec_String(&v_ca);
v_drop_Vec_String(&v_empty);
vstr_free(&v_b);
vstr_free(&v_a);
return _vt1053;
v_drop_Vec_Vec_String(&v_cols);
v_drop_Vec_Vec_String(&v_rows__a);
v_drop_Vec_String(&v_names);
v_drop_Vec_String(&v_lb);
v_drop_Vec_String(&v_la);
v_drop_Vec_String(&v_cb);
v_drop_Vec_String(&v_ca);
v_drop_Vec_String(&v_empty);
vstr_free(&v_b);
vstr_free(&v_a);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__pivot__longer_a4_fn(Vstd_frame__DynamicFrame v_f, VVec_String v_cols, VStr v_name__col, VStr v_value__col) {
VVec_Int64 _vt1054 = (VVec_Int64){0};
VVec_Int64 v_keep__idx = _vt1054;
_vt1054.data = NULL;
_vt1054.len = 0;
v_drop_Vec_Int64(&_vt1054);
VVec_Int64 _vt1055 = (VVec_Int64){0};
VVec_Int64 v_melt__idx = _vt1055;
_vt1055.data = NULL;
_vt1055.len = 0;
v_drop_Vec_Int64(&_vt1055);
int64_t v_c = ((int64_t)((int32_t)0));
while (1) {
int _vt1056 = ((v_c) < (vvec_Vec_String_len(&v_f.v_names)));
if (!(_vt1056)) break;
{
int v_is__melt = 0;
int64_t v_k = ((int64_t)((int32_t)0));
while (1) {
int _vt1057 = ((v_k) < (vvec_Vec_String_len(&v_cols)));
if (!(_vt1057)) break;
{
int64_t _vt1058 = (int64_t)(v_c);
if (_vt1058 < 0 || _vt1058 >= v_f.v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1059 = vstr_clone(v_f.v_names.data[_vt1058]);
int64_t _vt1060 = (int64_t)(v_k);
if (_vt1060 < 0 || _vt1060 >= v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1061 = vstr_clone(v_cols.data[_vt1060]);
if (vstr_eq(_vt1059, _vt1061)) {
v_is__melt = 1;
}
vstr_free(&_vt1061);
vstr_free(&_vt1059);
v_k = ((v_k) + ((1LL)));
}
}
if (v_is__melt) {
vvec_Vec_Int64_push(&v_melt__idx, v_c);
} else {
vvec_Vec_Int64_push(&v_keep__idx, v_c);
}
v_c = ((v_c) + ((1LL)));
}
}
VVec_String _vt1062 = (VVec_String){0};
VVec_String v_onames = _vt1062;
_vt1062.data = NULL;
_vt1062.len = 0;
v_drop_Vec_String(&_vt1062);
int64_t v_ki = ((int64_t)((int32_t)0));
while (1) {
int _vt1063 = ((v_ki) < (vvec_Vec_Int64_len(&v_keep__idx)));
if (!(_vt1063)) break;
{
int64_t _vt1064 = (int64_t)(v_ki);
if (_vt1064 < 0 || _vt1064 >= v_keep__idx.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt1065 = (int64_t)(v_keep__idx.data[_vt1064]);
if (_vt1065 < 0 || _vt1065 >= v_f.v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1066 = vstr_clone(v_f.v_names.data[_vt1065]);
VStr _vt1067 = vstr_clone(_vt1066);
vvec_Vec_String_push(&v_onames, _vt1067);
_vt1067.s = NULL;
vstr_free(&_vt1067);
vstr_free(&_vt1066);
v_ki = ((v_ki) + ((1LL)));
}
}
vvec_Vec_String_push(&v_onames, v_name__col);
v_name__col.s = NULL;
vvec_Vec_String_push(&v_onames, v_value__col);
v_value__col.s = NULL;
VVec_Vec_String _vt1068 = (VVec_Vec_String){0};
VVec_Vec_String v_ocols = _vt1068;
_vt1068.data = NULL;
_vt1068.len = 0;
v_drop_Vec_Vec_String(&_vt1068);
int64_t v_q = ((int64_t)((int32_t)0));
while (1) {
int _vt1069 = ((v_q) < (vvec_Vec_String_len(&v_onames)));
if (!(_vt1069)) break;
{
VVec_String _vt1070 = (VVec_String){0};
VVec_String v_e = _vt1070;
_vt1070.data = NULL;
_vt1070.len = 0;
v_drop_Vec_String(&_vt1070);
vvec_Vec_Vec_String_push(&v_ocols, v_e);
v_e.data = NULL;
v_e.len = 0;
v_q = ((v_q) + ((1LL)));
v_drop_Vec_String(&v_e);
}
}
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt1071 = ((v_r) < (v_f.v_nrows));
if (!(_vt1071)) break;
{
int64_t v_m = ((int64_t)((int32_t)0));
while (1) {
int _vt1072 = ((v_m) < (vvec_Vec_Int64_len(&v_melt__idx)));
if (!(_vt1072)) break;
{
int64_t v_oc = ((int64_t)((int32_t)0));
while (1) {
int _vt1073 = ((v_oc) < (vvec_Vec_Int64_len(&v_keep__idx)));
if (!(_vt1073)) break;
{
int64_t _vt1074 = (int64_t)(v_oc);
if (_vt1074 < 0 || _vt1074 >= v_ocols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1075 = v_clone_Vec_String(v_ocols.data[_vt1074]);
VVec_String _vt1076 = v_clone_Vec_String(_vt1075);
VVec_String v_kc = _vt1076;
_vt1076.data = NULL;
_vt1076.len = 0;
v_drop_Vec_String(&_vt1076);
v_drop_Vec_String(&_vt1075);
int64_t _vt1077 = (int64_t)(v_oc);
if (_vt1077 < 0 || _vt1077 >= v_keep__idx.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt1078 = (int64_t)(v_keep__idx.data[_vt1077]);
if (_vt1078 < 0 || _vt1078 >= v_f.v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1079 = v_clone_Vec_String(v_f.v_cols.data[_vt1078]);
int64_t _vt1080 = (int64_t)(v_r);
if (_vt1080 < 0 || _vt1080 >= _vt1079.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1081 = vstr_clone(_vt1079.data[_vt1080]);
VStr _vt1082 = vstr_clone(_vt1081);
vvec_Vec_String_push(&v_kc, _vt1082);
_vt1082.s = NULL;
vstr_free(&_vt1082);
vstr_free(&_vt1081);
v_drop_Vec_String(&_vt1079);
int64_t _vt1083 = (int64_t)(v_oc);
if (_vt1083 < 0 || _vt1083 >= v_ocols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1084 = v_kc;
v_kc.data = NULL;
v_kc.len = 0;
v_drop_Vec_String(&v_ocols.data[_vt1083]);
v_ocols.data[_vt1083] = _vt1084;
v_oc = ((v_oc) + ((1LL)));
v_drop_Vec_String(&v_kc);
}
}
int64_t _vt1085 = (int64_t)(vvec_Vec_Int64_len(&v_keep__idx));
if (_vt1085 < 0 || _vt1085 >= v_ocols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1086 = v_clone_Vec_String(v_ocols.data[_vt1085]);
VVec_String _vt1087 = v_clone_Vec_String(_vt1086);
VVec_String v_nc0 = _vt1087;
_vt1087.data = NULL;
_vt1087.len = 0;
v_drop_Vec_String(&_vt1087);
v_drop_Vec_String(&_vt1086);
int64_t _vt1088 = (int64_t)(v_m);
if (_vt1088 < 0 || _vt1088 >= v_melt__idx.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt1089 = (int64_t)(v_melt__idx.data[_vt1088]);
if (_vt1089 < 0 || _vt1089 >= v_f.v_names.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1090 = vstr_clone(v_f.v_names.data[_vt1089]);
VStr _vt1091 = vstr_clone(_vt1090);
vvec_Vec_String_push(&v_nc0, _vt1091);
_vt1091.s = NULL;
vstr_free(&_vt1091);
vstr_free(&_vt1090);
int64_t _vt1092 = (int64_t)(vvec_Vec_Int64_len(&v_keep__idx));
if (_vt1092 < 0 || _vt1092 >= v_ocols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1093 = v_nc0;
v_nc0.data = NULL;
v_nc0.len = 0;
v_drop_Vec_String(&v_ocols.data[_vt1092]);
v_ocols.data[_vt1092] = _vt1093;
int64_t _vt1094 = (int64_t)(((vvec_Vec_Int64_len(&v_keep__idx)) + (((int64_t)((int32_t)1)))));
if (_vt1094 < 0 || _vt1094 >= v_ocols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1095 = v_clone_Vec_String(v_ocols.data[_vt1094]);
VVec_String _vt1096 = v_clone_Vec_String(_vt1095);
VVec_String v_nc1 = _vt1096;
_vt1096.data = NULL;
_vt1096.len = 0;
v_drop_Vec_String(&_vt1096);
v_drop_Vec_String(&_vt1095);
int64_t _vt1097 = (int64_t)(v_m);
if (_vt1097 < 0 || _vt1097 >= v_melt__idx.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt1098 = (int64_t)(v_melt__idx.data[_vt1097]);
if (_vt1098 < 0 || _vt1098 >= v_f.v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1099 = v_clone_Vec_String(v_f.v_cols.data[_vt1098]);
int64_t _vt1100 = (int64_t)(v_r);
if (_vt1100 < 0 || _vt1100 >= _vt1099.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1101 = vstr_clone(_vt1099.data[_vt1100]);
VStr _vt1102 = vstr_clone(_vt1101);
vvec_Vec_String_push(&v_nc1, _vt1102);
_vt1102.s = NULL;
vstr_free(&_vt1102);
vstr_free(&_vt1101);
v_drop_Vec_String(&_vt1099);
int64_t _vt1103 = (int64_t)(((vvec_Vec_Int64_len(&v_keep__idx)) + (((int64_t)((int32_t)1)))));
if (_vt1103 < 0 || _vt1103 >= v_ocols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1104 = v_nc1;
v_nc1.data = NULL;
v_nc1.len = 0;
v_drop_Vec_String(&v_ocols.data[_vt1103]);
v_ocols.data[_vt1103] = _vt1104;
v_m = ((v_m) + ((1LL)));
v_drop_Vec_String(&v_nc1);
v_drop_Vec_String(&v_nc0);
}
}
v_r = ((v_r) + ((1LL)));
}
}
int64_t v_nr = ((v_f.v_nrows) * (vvec_Vec_Int64_len(&v_melt__idx)));
Vstd_frame__DynamicFrame _vt1105 = (Vstd_frame__DynamicFrame){ .v_names = v_onames, .v_cols = v_ocols, .v_nrows = v_nr };
Vstd_frame__DynamicFrame _vt1106 = _vt1105;
v_onames.data = NULL;
v_onames.len = 0;
v_ocols.data = NULL;
v_ocols.len = 0;
_vt1105.v_names.data = NULL;
_vt1105.v_names.len = 0;
_vt1105.v_cols.data = NULL;
_vt1105.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt1105);
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_Int64(&v_melt__idx);
v_drop_Vec_Int64(&v_keep__idx);
vstr_free(&v_value__col);
vstr_free(&v_name__col);
v_drop_Vec_String(&v_cols);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt1106;
v_drop_Vec_Vec_String(&v_ocols);
v_drop_Vec_String(&v_onames);
v_drop_Vec_Int64(&v_melt__idx);
v_drop_Vec_Int64(&v_keep__idx);
vstr_free(&v_value__col);
vstr_free(&v_name__col);
v_drop_Vec_String(&v_cols);
v_drop_std_frame__DynamicFrame(&v_f);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__qcut_a4_fn(Vstd_frame__DynamicFrame v_f, VStr v_src, VStr v_name, int64_t v_q) {
VVec_String _vt1107 = (VVec_String){0};
VVec_String v_empty = _vt1107;
_vt1107.data = NULL;
_vt1107.len = 0;
v_drop_Vec_String(&_vt1107);
VStr _vt1108 = vstr_clone(v_src);
VOption_Vec_String _vt1109 = v_std_frame___frame__col_a2_fn(&(v_f), _vt1108);
_vt1108.s = NULL;
VVec_String _vt1110 = (VVec_String){0};
if ((_vt1109.tag == 0)) {
VVec_String v_v = _vt1109.u.v0.v___0;
_vt1109.u.v0.v___0.data = NULL;
_vt1109.u.v0.v___0.len = 0;
_vt1110 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt1111;
}
if ((_vt1109.tag == 1)) {
_vt1110 = v_empty;
v_empty.data = NULL;
v_empty.len = 0;
goto _vt1111;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt1111:;
VVec_String v_key = _vt1110;
_vt1110.data = NULL;
_vt1110.len = 0;
v_drop_Vec_String(&_vt1110);
v_drop_Option_Vec_String(&_vt1109);
vstr_free(&_vt1108);
VVec_Float64 _vt1112 = (VVec_Float64){0};
VVec_Float64 v_nums = _vt1112;
_vt1112.data = NULL;
_vt1112.len = 0;
v_drop_Vec_Float64(&_vt1112);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt1113 = ((v_i) < (vvec_Vec_String_len(&v_key)));
if (!(_vt1113)) break;
{
int64_t _vt1114 = (int64_t)(v_i);
if (_vt1114 < 0 || _vt1114 >= v_key.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1115 = vstr_clone(v_key.data[_vt1114]);
VOption_Float64 _vt1116 = vstr_parse_float(_vt1115);
double _vt1117 = (double){0};
if ((_vt1116.tag == 0)) {
double v_x = _vt1116.u.v0.v___0;
_vt1117 = v_x;
goto _vt1118;
}
if ((_vt1116.tag == 1)) {
_vt1117 = ((0.0) / (0.0));
goto _vt1118;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt1118:;
vvec_Vec_Float64_push(&v_nums, _vt1117);
vstr_free(&_vt1115);
v_i = ((v_i) + ((1LL)));
}
}
VVec_Float64 _vt1119 = v_clone_Vec_Float64(v_nums);
VVec_Float64 v_s = _vt1119;
_vt1119.data = NULL;
_vt1119.len = 0;
v_drop_Vec_Float64(&_vt1119);
vvec_Vec_Float64_sort(&v_s);
VVec_Float64 _vt1120 = (VVec_Float64){0};
VVec_Float64 v_breaks = _vt1120;
_vt1120.data = NULL;
_vt1120.len = 0;
v_drop_Vec_Float64(&_vt1120);
int64_t v_b = ((int64_t)((int32_t)0));
while (1) {
int _vt1121 = ((v_b) <= (v_q));
if (!(_vt1121)) break;
{
double v_pos = ((((((double)(v_b))) * (((double)(((vvec_Vec_Float64_len(&v_s)) - (((int64_t)((int32_t)1))))))))) / (((double)(v_q))));
int64_t v_lo = (v_f2i64(v_pos));
int64_t _vt1122;
if (((((v_lo) + (((int64_t)((int32_t)1))))) < (vvec_Vec_Float64_len(&v_s)))) {
_vt1122 = ((v_lo) + (((int64_t)((int32_t)1))));
} else {
_vt1122 = v_lo;
}
int64_t v_hi = _vt1122;
double v_frac = ((v_pos) - (((double)(v_lo))));
int64_t _vt1123 = (int64_t)(v_lo);
if (_vt1123 < 0 || _vt1123 >= v_s.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
int64_t _vt1124 = (int64_t)(v_hi);
if (_vt1124 < 0 || _vt1124 >= v_s.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
vvec_Vec_Float64_push(&v_breaks, ((((v_s.data[_vt1123]) * (((1.0) - (v_frac))))) + (((v_s.data[_vt1124]) * (v_frac)))));
v_b = ((v_b) + ((1LL)));
}
}
VStr _vt1125 = vstr_clone(v_src);
VStr _vt1126 = vstr_clone(v_name);
Vstd_frame__DynamicFrame _vt1127 = v_std_frame___frame__cut_a4_fn(v_f, _vt1125, _vt1126, v_breaks);
Vstd_frame__DynamicFrame _vt1128 = _vt1127;
v_breaks.data = NULL;
v_breaks.len = 0;
_vt1125.s = NULL;
_vt1126.s = NULL;
v_f.v_names.data = NULL;
v_f.v_names.len = 0;
v_f.v_cols.data = NULL;
v_f.v_cols.len = 0;
_vt1127.v_names.data = NULL;
_vt1127.v_names.len = 0;
_vt1127.v_cols.data = NULL;
_vt1127.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt1127);
vstr_free(&_vt1126);
vstr_free(&_vt1125);
v_drop_Vec_Float64(&v_breaks);
v_drop_Vec_Float64(&v_s);
v_drop_Vec_Float64(&v_nums);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
vstr_free(&v_name);
vstr_free(&v_src);
v_drop_std_frame__DynamicFrame(&v_f);
return _vt1128;
v_drop_Vec_Float64(&v_breaks);
v_drop_Vec_Float64(&v_s);
v_drop_Vec_Float64(&v_nums);
v_drop_Vec_String(&v_key);
v_drop_Vec_String(&v_empty);
vstr_free(&v_name);
vstr_free(&v_src);
v_drop_std_frame__DynamicFrame(&v_f);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static Vstd_frame__DynamicFrame v_std_frame___frame__pivot__wider_a4_fn(Vstd_frame__DynamicFrame * v_f, VStr v_id, VStr v_key, VStr v_vcol) {
VVec_String _vt1129 = (VVec_String){0};
VVec_String v_empty = _vt1129;
_vt1129.data = NULL;
_vt1129.len = 0;
v_drop_Vec_String(&_vt1129);
VStr _vt1130 = vstr_clone(v_id);
VOption_Vec_String _vt1131 = v_std_frame___frame__col_a2_fn(v_f, _vt1130);
_vt1130.s = NULL;
VVec_String _vt1132 = (VVec_String){0};
if ((_vt1131.tag == 0)) {
VVec_String v_v = _vt1131.u.v0.v___0;
_vt1131.u.v0.v___0.data = NULL;
_vt1131.u.v0.v___0.len = 0;
_vt1132 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt1133;
}
if ((_vt1131.tag == 1)) {
VVec_String _vt1134 = v_clone_Vec_String(v_empty);
_vt1132 = _vt1134;
_vt1134.data = NULL;
_vt1134.len = 0;
v_drop_Vec_String(&_vt1134);
goto _vt1133;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt1133:;
VVec_String v_ci = _vt1132;
_vt1132.data = NULL;
_vt1132.len = 0;
v_drop_Vec_String(&_vt1132);
v_drop_Option_Vec_String(&_vt1131);
vstr_free(&_vt1130);
VVec_String _vt1135 = (VVec_String){0};
VVec_String v_e2 = _vt1135;
_vt1135.data = NULL;
_vt1135.len = 0;
v_drop_Vec_String(&_vt1135);
VVec_String _vt1136 = (VVec_String){0};
VVec_String v_e3 = _vt1136;
_vt1136.data = NULL;
_vt1136.len = 0;
v_drop_Vec_String(&_vt1136);
VStr _vt1137 = vstr_clone(v_key);
VOption_Vec_String _vt1138 = v_std_frame___frame__col_a2_fn(v_f, _vt1137);
_vt1137.s = NULL;
VVec_String _vt1139 = (VVec_String){0};
if ((_vt1138.tag == 0)) {
VVec_String v_v = _vt1138.u.v0.v___0;
_vt1138.u.v0.v___0.data = NULL;
_vt1138.u.v0.v___0.len = 0;
_vt1139 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt1140;
}
if ((_vt1138.tag == 1)) {
_vt1139 = v_e2;
v_e2.data = NULL;
v_e2.len = 0;
goto _vt1140;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt1140:;
VVec_String v_ck = _vt1139;
_vt1139.data = NULL;
_vt1139.len = 0;
v_drop_Vec_String(&_vt1139);
v_drop_Option_Vec_String(&_vt1138);
vstr_free(&_vt1137);
VStr _vt1141 = vstr_clone(v_vcol);
VOption_Vec_String _vt1142 = v_std_frame___frame__col_a2_fn(v_f, _vt1141);
_vt1141.s = NULL;
VVec_String _vt1143 = (VVec_String){0};
if ((_vt1142.tag == 0)) {
VVec_String v_v = _vt1142.u.v0.v___0;
_vt1142.u.v0.v___0.data = NULL;
_vt1142.u.v0.v___0.len = 0;
_vt1143 = v_v;
v_v.data = NULL;
v_v.len = 0;
v_drop_Vec_String(&v_v);
goto _vt1144;
}
if ((_vt1142.tag == 1)) {
_vt1143 = v_e3;
v_e3.data = NULL;
v_e3.len = 0;
goto _vt1144;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt1144:;
VVec_String v_cv = _vt1143;
_vt1143.data = NULL;
_vt1143.len = 0;
v_drop_Vec_String(&_vt1143);
v_drop_Option_Vec_String(&_vt1142);
vstr_free(&_vt1141);
VVec_String _vt1145 = (VVec_String){0};
VVec_String v_ids = _vt1145;
_vt1145.data = NULL;
_vt1145.len = 0;
v_drop_Vec_String(&_vt1145);
VVec_String _vt1146 = (VVec_String){0};
VVec_String v_keys = _vt1146;
_vt1146.data = NULL;
_vt1146.len = 0;
v_drop_Vec_String(&_vt1146);
int64_t v_i = ((int64_t)((int32_t)0));
while (1) {
int _vt1147 = 0;
if ((((v_i) < (vvec_Vec_String_len(&v_ci)))) == 1) {
_vt1147 = (((v_i) < (vvec_Vec_String_len(&v_ck))));
}
int _vt1148 = _vt1147;
if (!(_vt1148)) break;
{
int v_fa = 0;
int64_t v_k = ((int64_t)((int32_t)0));
while (1) {
int _vt1149 = ((v_k) < (vvec_Vec_String_len(&v_ids)));
if (!(_vt1149)) break;
{
int64_t _vt1150 = (int64_t)(v_k);
if (_vt1150 < 0 || _vt1150 >= v_ids.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1151 = vstr_clone(v_ids.data[_vt1150]);
int64_t _vt1152 = (int64_t)(v_i);
if (_vt1152 < 0 || _vt1152 >= v_ci.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1153 = vstr_clone(v_ci.data[_vt1152]);
if (vstr_eq(_vt1151, _vt1153)) {
v_fa = 1;
}
vstr_free(&_vt1153);
vstr_free(&_vt1151);
v_k = ((v_k) + ((1LL)));
}
}
if ((!(v_fa))) {
int64_t _vt1154 = (int64_t)(v_i);
if (_vt1154 < 0 || _vt1154 >= v_ci.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1155 = vstr_clone(v_ci.data[_vt1154]);
VStr _vt1156 = vstr_clone(_vt1155);
vvec_Vec_String_push(&v_ids, _vt1156);
_vt1156.s = NULL;
vstr_free(&_vt1156);
vstr_free(&_vt1155);
}
int v_fb = 0;
int64_t v_j = ((int64_t)((int32_t)0));
while (1) {
int _vt1157 = ((v_j) < (vvec_Vec_String_len(&v_keys)));
if (!(_vt1157)) break;
{
int64_t _vt1158 = (int64_t)(v_j);
if (_vt1158 < 0 || _vt1158 >= v_keys.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1159 = vstr_clone(v_keys.data[_vt1158]);
int64_t _vt1160 = (int64_t)(v_i);
if (_vt1160 < 0 || _vt1160 >= v_ck.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1161 = vstr_clone(v_ck.data[_vt1160]);
if (vstr_eq(_vt1159, _vt1161)) {
v_fb = 1;
}
vstr_free(&_vt1161);
vstr_free(&_vt1159);
v_j = ((v_j) + ((1LL)));
}
}
if ((!(v_fb))) {
int64_t _vt1162 = (int64_t)(v_i);
if (_vt1162 < 0 || _vt1162 >= v_ck.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1163 = vstr_clone(v_ck.data[_vt1162]);
VStr _vt1164 = vstr_clone(_vt1163);
vvec_Vec_String_push(&v_keys, _vt1164);
_vt1164.s = NULL;
vstr_free(&_vt1164);
vstr_free(&_vt1163);
}
v_i = ((v_i) + ((1LL)));
}
}
VVec_String _vt1165 = (VVec_String){ .data = (VStr*)valloc_or_abort((size_t)1 * sizeof(VStr)), .len = 1, .cap = 1 };
VStr _vt1166 = vstr_clone(v_id);
_vt1165.data[0] = _vt1166;
_vt1166.s = NULL;
VVec_String v_names = _vt1165;
_vt1165.data = NULL;
_vt1165.len = 0;
vstr_free(&_vt1166);
v_drop_Vec_String(&_vt1165);
int64_t v_k2 = ((int64_t)((int32_t)0));
while (1) {
int _vt1167 = ((v_k2) < (vvec_Vec_String_len(&v_keys)));
if (!(_vt1167)) break;
{
int64_t _vt1168 = (int64_t)(v_k2);
if (_vt1168 < 0 || _vt1168 >= v_keys.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1169 = vstr_clone(v_keys.data[_vt1168]);
VStr _vt1170 = vstr_clone(_vt1169);
vvec_Vec_String_push(&v_names, _vt1170);
_vt1170.s = NULL;
vstr_free(&_vt1170);
vstr_free(&_vt1169);
v_k2 = ((v_k2) + ((1LL)));
}
}
VVec_Vec_String _vt1171 = (VVec_Vec_String){0};
VVec_Vec_String v_rows = _vt1171;
_vt1171.data = NULL;
_vt1171.len = 0;
v_drop_Vec_Vec_String(&_vt1171);
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt1172 = ((v_r) < (vvec_Vec_String_len(&v_ids)));
if (!(_vt1172)) break;
{
VVec_String _vt1173 = (VVec_String){ .data = (VStr*)valloc_or_abort((size_t)1 * sizeof(VStr)), .len = 1, .cap = 1 };
int64_t _vt1174 = (int64_t)(v_r);
if (_vt1174 < 0 || _vt1174 >= v_ids.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1175 = vstr_clone(v_ids.data[_vt1174]);
VStr _vt1176 = vstr_clone(_vt1175);
_vt1173.data[0] = _vt1176;
_vt1176.s = NULL;
VVec_String v_row = _vt1173;
_vt1173.data = NULL;
_vt1173.len = 0;
vstr_free(&_vt1176);
vstr_free(&_vt1175);
v_drop_Vec_String(&_vt1173);
int64_t v_c2 = ((int64_t)((int32_t)0));
while (1) {
int _vt1177 = ((v_c2) < (vvec_Vec_String_len(&v_keys)));
if (!(_vt1177)) break;
{
VStr _vt1178 = vstr_from_bytes("", 0);
VStr v_found = _vt1178;
_vt1178.s = NULL;
vstr_free(&_vt1178);
int64_t v_t = ((int64_t)((int32_t)0));
while (1) {
int _vt1179 = 0;
if ((((v_t) < (vvec_Vec_String_len(&v_ci)))) == 1) {
_vt1179 = (((v_t) < (vvec_Vec_String_len(&v_ck))));
}
int _vt1180 = 0;
if ((_vt1179) == 1) {
_vt1180 = (((v_t) < (vvec_Vec_String_len(&v_cv))));
}
int _vt1181 = _vt1180;
if (!(_vt1181)) break;
{
int64_t _vt1182 = (int64_t)(v_t);
if (_vt1182 < 0 || _vt1182 >= v_ci.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1183 = vstr_clone(v_ci.data[_vt1182]);
int64_t _vt1184 = (int64_t)(v_r);
if (_vt1184 < 0 || _vt1184 >= v_ids.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1185 = vstr_clone(v_ids.data[_vt1184]);
int _vt1186 = 0;
if ((vstr_eq(_vt1183, _vt1185)) == 1) {
int64_t _vt1187 = (int64_t)(v_t);
if (_vt1187 < 0 || _vt1187 >= v_ck.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1188 = vstr_clone(v_ck.data[_vt1187]);
int64_t _vt1189 = (int64_t)(v_c2);
if (_vt1189 < 0 || _vt1189 >= v_keys.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1190 = vstr_clone(v_keys.data[_vt1189]);
_vt1186 = (vstr_eq(_vt1188, _vt1190));
vstr_free(&_vt1190);
vstr_free(&_vt1188);
}
if (_vt1186) {
int64_t _vt1191 = (int64_t)(v_t);
if (_vt1191 < 0 || _vt1191 >= v_cv.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1192 = vstr_clone(v_cv.data[_vt1191]);
VStr _vt1193 = vstr_clone(_vt1192);
VStr _vt1194 = _vt1193;
_vt1193.s = NULL;
vstr_free(&_vt1193);
vstr_free(&_vt1192);
vstr_free(&v_found);
v_found = _vt1194;
}
vstr_free(&_vt1185);
vstr_free(&_vt1183);
v_t = ((v_t) + ((1LL)));
}
}
vvec_Vec_String_push(&v_row, v_found);
v_found.s = NULL;
v_c2 = ((v_c2) + ((1LL)));
vstr_free(&v_found);
}
}
vvec_Vec_Vec_String_push(&v_rows, v_row);
v_row.data = NULL;
v_row.len = 0;
v_r = ((v_r) + ((1LL)));
v_drop_Vec_String(&v_row);
}
}
VVec_Vec_String _vt1195 = (VVec_Vec_String){0};
VVec_Vec_String v_cols = _vt1195;
_vt1195.data = NULL;
_vt1195.len = 0;
v_drop_Vec_Vec_String(&_vt1195);
int64_t v_cc = ((int64_t)((int32_t)0));
while (1) {
int _vt1196 = ((v_cc) < (vvec_Vec_String_len(&v_names)));
if (!(_vt1196)) break;
{
VVec_String _vt1197 = (VVec_String){0};
VVec_String v_col = _vt1197;
_vt1197.data = NULL;
_vt1197.len = 0;
v_drop_Vec_String(&_vt1197);
int64_t v_rr = ((int64_t)((int32_t)0));
while (1) {
int _vt1198 = ((v_rr) < (vvec_Vec_Vec_String_len(&v_rows)));
if (!(_vt1198)) break;
{
int64_t _vt1199 = (int64_t)(v_rr);
if (_vt1199 < 0 || _vt1199 >= v_rows.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1200 = v_clone_Vec_String(v_rows.data[_vt1199]);
int64_t _vt1201 = (int64_t)(v_cc);
if (_vt1201 < 0 || _vt1201 >= _vt1200.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1202 = vstr_clone(_vt1200.data[_vt1201]);
VStr _vt1203 = vstr_clone(_vt1202);
vvec_Vec_String_push(&v_col, _vt1203);
_vt1203.s = NULL;
vstr_free(&_vt1203);
vstr_free(&_vt1202);
v_drop_Vec_String(&_vt1200);
v_rr = ((v_rr) + ((1LL)));
}
}
vvec_Vec_Vec_String_push(&v_cols, v_col);
v_col.data = NULL;
v_col.len = 0;
v_cc = ((v_cc) + ((1LL)));
v_drop_Vec_String(&v_col);
}
}
Vstd_frame__DynamicFrame _vt1204 = (Vstd_frame__DynamicFrame){ .v_names = v_names, .v_cols = v_cols, .v_nrows = vvec_Vec_String_len(&v_ids) };
Vstd_frame__DynamicFrame _vt1205 = _vt1204;
v_names.data = NULL;
v_names.len = 0;
v_cols.data = NULL;
v_cols.len = 0;
_vt1204.v_names.data = NULL;
_vt1204.v_names.len = 0;
_vt1204.v_cols.data = NULL;
_vt1204.v_cols.len = 0;
v_drop_std_frame__DynamicFrame(&_vt1204);
v_drop_Vec_Vec_String(&v_cols);
v_drop_Vec_Vec_String(&v_rows);
v_drop_Vec_String(&v_names);
v_drop_Vec_String(&v_keys);
v_drop_Vec_String(&v_ids);
v_drop_Vec_String(&v_cv);
v_drop_Vec_String(&v_ck);
v_drop_Vec_String(&v_e3);
v_drop_Vec_String(&v_e2);
v_drop_Vec_String(&v_ci);
v_drop_Vec_String(&v_empty);
vstr_free(&v_vcol);
vstr_free(&v_key);
vstr_free(&v_id);
return _vt1205;
v_drop_Vec_Vec_String(&v_cols);
v_drop_Vec_Vec_String(&v_rows);
v_drop_Vec_String(&v_names);
v_drop_Vec_String(&v_keys);
v_drop_Vec_String(&v_ids);
v_drop_Vec_String(&v_cv);
v_drop_Vec_String(&v_ck);
v_drop_Vec_String(&v_e3);
v_drop_Vec_String(&v_e2);
v_drop_Vec_String(&v_ci);
v_drop_Vec_String(&v_empty);
vstr_free(&v_vcol);
vstr_free(&v_key);
vstr_free(&v_id);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static int v_std_csv___is__na_a1_fn(VStr * v_s) {
VStr _vt1206 = vstr_from_bytes("", 0);
int _vt1207 = 1;
if ((vstr_eq((*v_s), _vt1206)) == 0) {
VStr _vt1208 = vstr_from_bytes("NA", 2);
_vt1207 = (vstr_eq((*v_s), _vt1208));
vstr_free(&_vt1208);
}
int _vt1209 = 1;
if ((_vt1207) == 0) {
VStr _vt1210 = vstr_from_bytes("null", 4);
_vt1209 = (vstr_eq((*v_s), _vt1210));
vstr_free(&_vt1210);
}
int _vt1211 = _vt1209;
vstr_free(&_vt1206);
return _vt1211;
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VResult_std_csv__CsvTable_String v_std_csv___build__table_a2_fn(VVec_Vec_String v_rows, int v_skip__ragged) {
if (((vvec_Vec_Vec_String_len(&v_rows)) == ((0LL)))) {
VStr _vt1212 = vstr_from_bytes("empty csv: no rows", 18);
VResult_std_csv__CsvTable_String _vt1213 = (VResult_std_csv__CsvTable_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt1212 } } };
VResult_std_csv__CsvTable_String _vt1214 = _vt1213;
_vt1212.s = NULL;
switch (_vt1213.tag) {
case 0: _vt1213.u.v0.v___0.v_header.data = NULL;
_vt1213.u.v0.v___0.v_header.len = 0;
_vt1213.u.v0.v___0.v_rows.data = NULL;
_vt1213.u.v0.v___0.v_rows.len = 0;
break;
case 1: _vt1213.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_csv__CsvTable_String(&_vt1213);
vstr_free(&_vt1212);
v_drop_Vec_Vec_String(&v_rows);
return _vt1214;
}
int64_t _vt1215 = (int64_t)((int32_t)0);
if (_vt1215 < 0 || _vt1215 >= v_rows.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1216 = v_clone_Vec_String(v_rows.data[_vt1215]);
int64_t v_ncols = vvec_Vec_String_len(&_vt1216);
v_drop_Vec_String(&_vt1216);
VVec_String _vt1217 = (VVec_String){0};
VVec_String v_header = _vt1217;
_vt1217.data = NULL;
_vt1217.len = 0;
v_drop_Vec_String(&_vt1217);
int64_t v_c = ((int64_t)((int32_t)0));
while (1) {
int _vt1218 = ((v_c) < (v_ncols));
if (!(_vt1218)) break;
{
int64_t _vt1219 = (int64_t)((int32_t)0);
if (_vt1219 < 0 || _vt1219 >= v_rows.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1220 = v_clone_Vec_String(v_rows.data[_vt1219]);
int64_t _vt1221 = (int64_t)(v_c);
if (_vt1221 < 0 || _vt1221 >= _vt1220.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1222 = vstr_clone(_vt1220.data[_vt1221]);
vvec_Vec_String_push(&v_header, _vt1222);
_vt1222.s = NULL;
vstr_free(&_vt1222);
v_drop_Vec_String(&_vt1220);
v_c += ((int64_t)((int32_t)1));
}
}
VVec_Vec_String _vt1223 = (VVec_Vec_String){0};
VVec_Vec_String v_data = _vt1223;
_vt1223.data = NULL;
_vt1223.len = 0;
v_drop_Vec_Vec_String(&_vt1223);
int64_t v_r = ((int64_t)((int32_t)1));
VStr _vt1224 = vstr_from_bytes("", 0);
VStr v_err = _vt1224;
_vt1224.s = NULL;
vstr_free(&_vt1224);
while (1) {
int _vt1225 = ((v_r) < (vvec_Vec_Vec_String_len(&v_rows)));
if (!(_vt1225)) break;
{
int64_t _vt1226 = (int64_t)(v_r);
if (_vt1226 < 0 || _vt1226 >= v_rows.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1227 = v_clone_Vec_String(v_rows.data[_vt1226]);
if (((vvec_Vec_String_len(&_vt1227)) != (v_ncols))) {
if (v_skip__ragged) {
v_r += ((int64_t)((int32_t)1));
} else {
VStr _vt1228 = vstr_from_bytes("ragged row at ", 14);
VStr _vt1229 = vstr_from_i64(((v_r) + (((int64_t)((int32_t)1)))));
VStr _vt1230 = vstr_concat(_vt1228, _vt1229);
VStr _vt1231 = _vt1230;
_vt1230.s = NULL;
vstr_free(&_vt1230);
vstr_free(&_vt1229);
vstr_free(&_vt1228);
vstr_free(&v_err);
v_err = _vt1231;
v_r = vvec_Vec_Vec_String_len(&v_rows);
}
0;
} else {
int64_t _vt1232 = (int64_t)(v_r);
if (_vt1232 < 0 || _vt1232 >= v_rows.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1233 = v_clone_Vec_String(v_rows.data[_vt1232]);
vvec_Vec_Vec_String_push(&v_data, _vt1233);
_vt1233.data = NULL;
_vt1233.len = 0;
v_drop_Vec_String(&_vt1233);
v_r += ((int64_t)((int32_t)1));
}
0;
v_drop_Vec_String(&_vt1227);
}
}
VStr _vt1234 = vstr_from_bytes("", 0);
if ((!vstr_eq(v_err, _vt1234))) {
vstr_free(&_vt1234);
VResult_std_csv__CsvTable_String _vt1235 = (VResult_std_csv__CsvTable_String){ .tag = 1, .u = { .v1 = { .v___0 = v_err } } };
VResult_std_csv__CsvTable_String _vt1236 = _vt1235;
v_err.s = NULL;
switch (_vt1235.tag) {
case 0: _vt1235.u.v0.v___0.v_header.data = NULL;
_vt1235.u.v0.v___0.v_header.len = 0;
_vt1235.u.v0.v___0.v_rows.data = NULL;
_vt1235.u.v0.v___0.v_rows.len = 0;
break;
case 1: _vt1235.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_csv__CsvTable_String(&_vt1235);
vstr_free(&v_err);
v_drop_Vec_Vec_String(&v_data);
v_drop_Vec_String(&v_header);
v_drop_Vec_Vec_String(&v_rows);
return _vt1236;
}
vstr_free(&_vt1234);
Vstd_csv__CsvTable _vt1237 = (Vstd_csv__CsvTable){ .v_header = v_header, .v_rows = v_data };
VResult_std_csv__CsvTable_String _vt1238 = (VResult_std_csv__CsvTable_String){ .tag = 0, .u = { .v0 = { .v___0 = _vt1237 } } };
VResult_std_csv__CsvTable_String _vt1239 = _vt1238;
v_data.data = NULL;
v_data.len = 0;
v_header.data = NULL;
v_header.len = 0;
_vt1237.v_header.data = NULL;
_vt1237.v_header.len = 0;
_vt1237.v_rows.data = NULL;
_vt1237.v_rows.len = 0;
switch (_vt1238.tag) {
case 0: _vt1238.u.v0.v___0.v_header.data = NULL;
_vt1238.u.v0.v___0.v_header.len = 0;
_vt1238.u.v0.v___0.v_rows.data = NULL;
_vt1238.u.v0.v___0.v_rows.len = 0;
break;
case 1: _vt1238.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_csv__CsvTable_String(&_vt1238);
v_drop_std_csv__CsvTable(&_vt1237);
vstr_free(&v_err);
v_drop_Vec_Vec_String(&v_data);
v_drop_Vec_String(&v_header);
v_drop_Vec_Vec_String(&v_rows);
return _vt1239;
vstr_free(&v_err);
v_drop_Vec_Vec_String(&v_data);
v_drop_Vec_String(&v_header);
v_drop_Vec_Vec_String(&v_rows);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VResult_std_csv__CsvTable_String v_std_csv___read__csv_a2_fn(VStr v_path, int v_strict) {
VResult_String_String _vt1240 = v_read_file_wrap(v_path);
VStr _vt1241 = (VStr){0};
if (_vt1240.tag == 1) {
VStr _vt1242 = _vt1240.u.v1.v___0;
_vt1240.u.v1.v___0.s = NULL;
vstr_free(&_vt1241);
v_drop_Result_String_String(&_vt1240);
vstr_free(&v_path);
return (VResult_std_csv__CsvTable_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt1242 } } };
}
_vt1241 = _vt1240.u.v0.v___0;
_vt1240.u.v1.v___0.s = NULL;
_vt1240.u.v0.v___0.s = NULL;
VStr v_text = _vt1241;
_vt1241.s = NULL;
vstr_free(&_vt1241);
v_drop_Result_String_String(&_vt1240);
VResult_Vec_Vec_String_String _vt1243 = v_csv_rows_wrap(v_text, v_strict);
VVec_Vec_String _vt1244 = (VVec_Vec_String){0};
if (_vt1243.tag == 1) {
VStr _vt1245 = _vt1243.u.v1.v___0;
_vt1243.u.v1.v___0.s = NULL;
v_drop_Vec_Vec_String(&_vt1244);
v_drop_Result_Vec_Vec_String_String(&_vt1243);
vstr_free(&v_text);
vstr_free(&v_path);
return (VResult_std_csv__CsvTable_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt1245 } } };
}
_vt1244 = _vt1243.u.v0.v___0;
_vt1243.u.v1.v___0.s = NULL;
_vt1243.u.v0.v___0.data = NULL;
_vt1243.u.v0.v___0.len = 0;
VVec_Vec_String v_rows = _vt1244;
_vt1244.data = NULL;
_vt1244.len = 0;
v_drop_Vec_Vec_String(&_vt1244);
v_drop_Result_Vec_Vec_String_String(&_vt1243);
VResult_std_csv__CsvTable_String _vt1246 = v_std_csv___build__table_a2_fn(v_rows, 0);
VResult_std_csv__CsvTable_String _vt1247 = _vt1246;
v_rows.data = NULL;
v_rows.len = 0;
switch (_vt1246.tag) {
case 0: _vt1246.u.v0.v___0.v_header.data = NULL;
_vt1246.u.v0.v___0.v_header.len = 0;
_vt1246.u.v0.v___0.v_rows.data = NULL;
_vt1246.u.v0.v___0.v_rows.len = 0;
break;
case 1: _vt1246.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_csv__CsvTable_String(&_vt1246);
v_drop_Vec_Vec_String(&v_rows);
vstr_free(&v_text);
vstr_free(&v_path);
return _vt1247;
v_drop_Vec_Vec_String(&v_rows);
vstr_free(&v_text);
vstr_free(&v_path);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VResult_std_csv__CsvTable_String v_std_csv___read__csv__lenient_a2_fn(VStr v_path, int64_t v_max__bad) {
VResult_String_String _vt1248 = v_read_file_wrap(v_path);
VStr _vt1249 = (VStr){0};
if (_vt1248.tag == 1) {
VStr _vt1250 = _vt1248.u.v1.v___0;
_vt1248.u.v1.v___0.s = NULL;
vstr_free(&_vt1249);
v_drop_Result_String_String(&_vt1248);
vstr_free(&v_path);
return (VResult_std_csv__CsvTable_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt1250 } } };
}
_vt1249 = _vt1248.u.v0.v___0;
_vt1248.u.v1.v___0.s = NULL;
_vt1248.u.v0.v___0.s = NULL;
VStr v_text = _vt1249;
_vt1249.s = NULL;
vstr_free(&_vt1249);
v_drop_Result_String_String(&_vt1248);
VStr _vt1251 = vstr_clone(v_text);
VResult_Vec_Vec_String_String _vt1252 = v_csv_rows_wrap(_vt1251, 0);
VVec_Vec_String _vt1253 = (VVec_Vec_String){0};
if (_vt1252.tag == 1) {
VStr _vt1254 = _vt1252.u.v1.v___0;
_vt1252.u.v1.v___0.s = NULL;
v_drop_Vec_Vec_String(&_vt1253);
v_drop_Result_Vec_Vec_String_String(&_vt1252);
vstr_free(&_vt1251);
vstr_free(&v_text);
vstr_free(&v_path);
return (VResult_std_csv__CsvTable_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt1254 } } };
}
_vt1253 = _vt1252.u.v0.v___0;
_vt1252.u.v1.v___0.s = NULL;
_vt1252.u.v0.v___0.data = NULL;
_vt1252.u.v0.v___0.len = 0;
VVec_Vec_String v_rows = _vt1253;
_vt1253.data = NULL;
_vt1253.len = 0;
v_drop_Vec_Vec_String(&_vt1253);
v_drop_Result_Vec_Vec_String_String(&_vt1252);
vstr_free(&_vt1251);
VVec_Int64 _vt1255 = v_csv_bad_rows_wrap(v_text);
VVec_Int64 v_bad = _vt1255;
_vt1255.data = NULL;
_vt1255.len = 0;
v_drop_Vec_Int64(&_vt1255);
if (((vvec_Vec_Int64_len(&v_bad)) > (v_max__bad))) {
VStr _vt1256 = vstr_from_bytes("too many malformed rows: ", 25);
VStr _vt1257 = vstr_from_i64(vvec_Vec_Int64_len(&v_bad));
VStr _vt1258 = vstr_concat(_vt1256, _vt1257);
VResult_std_csv__CsvTable_String _vt1259 = (VResult_std_csv__CsvTable_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt1258 } } };
VResult_std_csv__CsvTable_String _vt1260 = _vt1259;
_vt1258.s = NULL;
switch (_vt1259.tag) {
case 0: _vt1259.u.v0.v___0.v_header.data = NULL;
_vt1259.u.v0.v___0.v_header.len = 0;
_vt1259.u.v0.v___0.v_rows.data = NULL;
_vt1259.u.v0.v___0.v_rows.len = 0;
break;
case 1: _vt1259.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_csv__CsvTable_String(&_vt1259);
vstr_free(&_vt1258);
vstr_free(&_vt1257);
vstr_free(&_vt1256);
v_drop_Vec_Int64(&v_bad);
v_drop_Vec_Vec_String(&v_rows);
vstr_free(&v_text);
vstr_free(&v_path);
return _vt1260;
}
VResult_std_csv__CsvTable_String _vt1261 = v_std_csv___build__table_a2_fn(v_rows, 1);
VResult_std_csv__CsvTable_String _vt1262 = _vt1261;
v_rows.data = NULL;
v_rows.len = 0;
switch (_vt1261.tag) {
case 0: _vt1261.u.v0.v___0.v_header.data = NULL;
_vt1261.u.v0.v___0.v_header.len = 0;
_vt1261.u.v0.v___0.v_rows.data = NULL;
_vt1261.u.v0.v___0.v_rows.len = 0;
break;
case 1: _vt1261.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_csv__CsvTable_String(&_vt1261);
v_drop_Vec_Int64(&v_bad);
v_drop_Vec_Vec_String(&v_rows);
vstr_free(&v_text);
vstr_free(&v_path);
return _vt1262;
v_drop_Vec_Int64(&v_bad);
v_drop_Vec_Vec_String(&v_rows);
vstr_free(&v_text);
vstr_free(&v_path);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VResult_std_csv__CsvTable_String v_std_csv___read__json_a1_fn(VStr v_path) {
VResult_String_String _vt1263 = v_read_file_wrap(v_path);
VStr _vt1264 = (VStr){0};
if (_vt1263.tag == 1) {
VStr _vt1265 = _vt1263.u.v1.v___0;
_vt1263.u.v1.v___0.s = NULL;
vstr_free(&_vt1264);
v_drop_Result_String_String(&_vt1263);
vstr_free(&v_path);
return (VResult_std_csv__CsvTable_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt1265 } } };
}
_vt1264 = _vt1263.u.v0.v___0;
_vt1263.u.v1.v___0.s = NULL;
_vt1263.u.v0.v___0.s = NULL;
VStr v_text = _vt1264;
_vt1264.s = NULL;
vstr_free(&_vt1264);
v_drop_Result_String_String(&_vt1263);
VResult_Vec_Vec_String_String _vt1266 = v_json_rows_wrap(v_text);
VVec_Vec_String _vt1267 = (VVec_Vec_String){0};
if (_vt1266.tag == 1) {
VStr _vt1268 = _vt1266.u.v1.v___0;
_vt1266.u.v1.v___0.s = NULL;
v_drop_Vec_Vec_String(&_vt1267);
v_drop_Result_Vec_Vec_String_String(&_vt1266);
vstr_free(&v_text);
vstr_free(&v_path);
return (VResult_std_csv__CsvTable_String){ .tag = 1, .u = { .v1 = { .v___0 = _vt1268 } } };
}
_vt1267 = _vt1266.u.v0.v___0;
_vt1266.u.v1.v___0.s = NULL;
_vt1266.u.v0.v___0.data = NULL;
_vt1266.u.v0.v___0.len = 0;
VVec_Vec_String v_rows = _vt1267;
_vt1267.data = NULL;
_vt1267.len = 0;
v_drop_Vec_Vec_String(&_vt1267);
v_drop_Result_Vec_Vec_String_String(&_vt1266);
VResult_std_csv__CsvTable_String _vt1269 = v_std_csv___build__table_a2_fn(v_rows, 0);
VResult_std_csv__CsvTable_String _vt1270 = _vt1269;
v_rows.data = NULL;
v_rows.len = 0;
switch (_vt1269.tag) {
case 0: _vt1269.u.v0.v___0.v_header.data = NULL;
_vt1269.u.v0.v___0.v_header.len = 0;
_vt1269.u.v0.v___0.v_rows.data = NULL;
_vt1269.u.v0.v___0.v_rows.len = 0;
break;
case 1: _vt1269.u.v1.v___0.s = NULL;
break;
default: break;
}
v_drop_Result_std_csv__CsvTable_String(&_vt1269);
v_drop_Vec_Vec_String(&v_rows);
vstr_free(&v_text);
vstr_free(&v_path);
return _vt1270;
v_drop_Vec_Vec_String(&v_rows);
vstr_free(&v_text);
vstr_free(&v_path);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_csv___infer__schema__ex_a2_fn(Vstd_csv__CsvTable * v_t, int v_detect__bool) {
VVec_String _vt1271 = (VVec_String){0};
VVec_String v_kinds = _vt1271;
_vt1271.data = NULL;
_vt1271.len = 0;
v_drop_Vec_String(&_vt1271);
int64_t v_ncols = vvec_Vec_String_len(&v_t->v_header);
int64_t v_c = ((int64_t)((int32_t)0));
while (1) {
int _vt1272 = ((v_c) < (v_ncols));
if (!(_vt1272)) break;
{
int32_t v_level = (int32_t)0;
int32_t v_seen = (int32_t)0;
int64_t v_r = ((int64_t)((int32_t)0));
while (1) {
int _vt1273 = 0;
if ((((v_r) < (vvec_Vec_Vec_String_len(&v_t->v_rows)))) == 1) {
_vt1273 = (((v_seen) < ((int32_t)1000)));
}
int _vt1274 = _vt1273;
if (!(_vt1274)) break;
{
int64_t _vt1275 = (int64_t)(v_r);
if (_vt1275 < 0 || _vt1275 >= v_t->v_rows.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VVec_String _vt1276 = v_clone_Vec_String(v_t->v_rows.data[_vt1275]);
int64_t _vt1277 = (int64_t)(v_c);
if (_vt1277 < 0 || _vt1277 >= _vt1276.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1278 = vstr_clone(_vt1276.data[_vt1277]);
VStr v_cell = _vt1278;
_vt1278.s = NULL;
vstr_free(&_vt1278);
v_drop_Vec_String(&_vt1276);
if ((!(v_std_csv___is__na_a1_fn(&(v_cell))))) {
v_seen += (int32_t)1;
if (((v_level) == ((int32_t)0))) {
VOption_Int64 _vt1279 = vstr_parse_int(v_cell);
int _vt1280 = (int){0};
if ((_vt1279.tag == 0)) {
int64_t v_v = _vt1279.u.v0.v___0;
_vt1280 = 1;
goto _vt1281;
}
if ((_vt1279.tag == 1)) {
_vt1280 = 0;
goto _vt1281;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt1281:;
int v_ok = _vt1280;
if ((!(v_ok))) {
v_level = (int32_t)1;
}
}
if (((v_level) == ((int32_t)1))) {
VOption_Float64 _vt1282 = vstr_parse_float(v_cell);
int _vt1283 = (int){0};
if ((_vt1282.tag == 0)) {
double v_v = _vt1282.u.v0.v___0;
_vt1283 = 1;
goto _vt1284;
}
if ((_vt1282.tag == 1)) {
_vt1283 = 0;
goto _vt1284;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt1284:;
int v_ok = _vt1283;
if ((!(v_ok))) {
v_level = (int32_t)2;
}
}
int _vt1285 = 0;
if ((v_detect__bool) == 1) {
_vt1285 = (((v_level) == ((int32_t)2)));
}
if (_vt1285) {
VStr _vt1286 = vstr_from_bytes("true", 4);
int _vt1287 = 0;
if (((!vstr_eq(v_cell, _vt1286))) == 1) {
VStr _vt1288 = vstr_from_bytes("false", 5);
_vt1287 = ((!vstr_eq(v_cell, _vt1288)));
vstr_free(&_vt1288);
}
if (_vt1287) {
v_level = (int32_t)3;
}
vstr_free(&_vt1286);
}
}
v_r += ((int64_t)((int32_t)1));
vstr_free(&v_cell);
}
}
VStr _vt1289 = (VStr){0};
if (((v_level) == ((int32_t)0))) {
VStr _vt1290 = vstr_from_bytes("int", 3);
_vt1289 = _vt1290;
_vt1290.s = NULL;
vstr_free(&_vt1290);
} else {
VStr _vt1291 = (VStr){0};
if (((v_level) == ((int32_t)1))) {
VStr _vt1292 = vstr_from_bytes("float", 5);
_vt1291 = _vt1292;
_vt1292.s = NULL;
vstr_free(&_vt1292);
} else {
int _vt1293 = 0;
if ((v_detect__bool) == 1) {
_vt1293 = (((v_level) == ((int32_t)2)));
}
VStr _vt1294 = (VStr){0};
if (_vt1293) {
VStr _vt1295 = vstr_from_bytes("bool", 4);
_vt1294 = _vt1295;
_vt1295.s = NULL;
vstr_free(&_vt1295);
} else {
VStr _vt1296 = vstr_from_bytes("string", 6);
_vt1294 = _vt1296;
_vt1296.s = NULL;
vstr_free(&_vt1296);
}
_vt1291 = _vt1294;
_vt1294.s = NULL;
vstr_free(&_vt1294);
}
_vt1289 = _vt1291;
_vt1291.s = NULL;
vstr_free(&_vt1291);
}
VStr v_name = _vt1289;
_vt1289.s = NULL;
vstr_free(&_vt1289);
vvec_Vec_String_push(&v_kinds, v_name);
v_name.s = NULL;
v_c += ((int64_t)((int32_t)1));
vstr_free(&v_name);
}
}
VVec_String _vt1297 = v_kinds;
v_kinds.data = NULL;
v_kinds.len = 0;
v_drop_Vec_String(&v_kinds);
return _vt1297;
v_drop_Vec_String(&v_kinds);
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VVec_String v_std_csv___infer__schema_a1_fn(Vstd_csv__CsvTable * v_t) {
VVec_String _vt1298 = v_std_csv___infer__schema__ex_a2_fn(v_t, 0);
VVec_String _vt1299 = _vt1298;
_vt1298.data = NULL;
_vt1298.len = 0;
v_drop_Vec_String(&_vt1298);
return _vt1299;
{ fprintf(stderr, "missing return\n"); abort(); }
}

static VStr v_crystallize__digest___crystallize__trail_a2_fn(VStr v_trail__title, VStr v_serialized__entries) {
VStr _vt1300 = vstr_from_bytes("\n", 1);
VVec_String _vt1301 = vstr_split(v_serialized__entries, _vt1300);
VVec_String v_lines = _vt1301;
_vt1301.data = NULL;
_vt1301.len = 0;
v_drop_Vec_String(&_vt1301);
vstr_free(&_vt1300);
VStringIndex_ _vt1302 = vsi_new();
VStringIndex_ v_seen__urls = _vt1302;
_vt1302.keys = NULL;
_vt1302.hashes = NULL;
_vt1302.buckets = NULL;
_vt1302.len = 0;
_vt1302.cap = 0;
_vt1302.bucket_cap = 0;
v_drop_StringIndex_(&_vt1302);
VStringIndex_ _vt1303 = vsi_new();
VStringIndex_ v_seen__excerpts = _vt1303;
_vt1303.keys = NULL;
_vt1303.hashes = NULL;
_vt1303.buckets = NULL;
_vt1303.len = 0;
_vt1303.cap = 0;
_vt1303.bucket_cap = 0;
v_drop_StringIndex_(&_vt1303);
VStr _vt1304 = vstr_from_bytes("", 0);
VStr v_sections = _vt1304;
_vt1304.s = NULL;
vstr_free(&_vt1304);
int64_t v_count = (0LL);
VVec_String _vt1305 = v_clone_Vec_String(v_lines);
{
int64_t _vt1306 = 0;
int64_t _vt1306_len = _vt1305.len;
for (; _vt1306 < _vt1306_len; ++_vt1306) {
VStr v_line = vstr_clone(_vt1305.data[_vt1306]);
if (((vstr_len(v_line)) > ((0LL)))) {
VStr _vt1307 = vstr_from_bytes("\t", 1);
VVec_String _vt1308 = vstr_split(v_line, _vt1307);
VVec_String v_cols = _vt1308;
_vt1308.data = NULL;
_vt1308.len = 0;
v_drop_Vec_String(&_vt1308);
vstr_free(&_vt1307);
if (((vvec_Vec_String_len(&v_cols)) >= ((2LL)))) {
int64_t _vt1309 = (int64_t)(((int64_t)((int32_t)0)));
if (_vt1309 < 0 || _vt1309 >= v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1310 = vstr_clone(v_cols.data[_vt1309]);
VStr _vt1311 = vstr_clone(_vt1310);
VStr v_title = _vt1311;
_vt1311.s = NULL;
vstr_free(&_vt1311);
vstr_free(&_vt1310);
int64_t _vt1312 = (int64_t)(((int64_t)((int32_t)1)));
if (_vt1312 < 0 || _vt1312 >= v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1313 = vstr_clone(v_cols.data[_vt1312]);
VStr _vt1314 = vstr_clone(_vt1313);
VStr v_url = _vt1314;
_vt1314.s = NULL;
vstr_free(&_vt1314);
vstr_free(&_vt1313);
VStr _vt1315 = (VStr){0};
if (((vvec_Vec_String_len(&v_cols)) >= ((3LL)))) {
int64_t _vt1316 = (int64_t)(((int64_t)((int32_t)2)));
if (_vt1316 < 0 || _vt1316 >= v_cols.len) { fprintf(stderr, "index out of bounds\n"); abort(); }
VStr _vt1317 = vstr_clone(v_cols.data[_vt1316]);
VStr _vt1318 = vstr_clone(_vt1317);
_vt1315 = _vt1318;
_vt1318.s = NULL;
vstr_free(&_vt1318);
vstr_free(&_vt1317);
} else {
VStr _vt1319 = vstr_from_bytes("", 0);
_vt1315 = _vt1319;
_vt1319.s = NULL;
vstr_free(&_vt1319);
}
VStr v_excerpt = _vt1315;
_vt1315.s = NULL;
vstr_free(&_vt1315);
VStr _vt1320 = vstr_clone(v_url);
VOption_Int64 _vt1321 = vsi_get(&v_seen__urls, _vt1320);
int _vt1322 = (int){0};
if ((_vt1321.tag == 0)) {
_vt1322 = 0;
goto _vt1323;
}
if ((_vt1321.tag == 1)) {
_vt1322 = 1;
goto _vt1323;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt1323:;
int v_is__new__url = _vt1322;
vstr_free(&_vt1320);
int _vt1324 = 0;
if ((v_is__new__url) == 1) {
_vt1324 = (((vstr_len(v_url)) > ((0LL))));
}
if (_vt1324) {
VStr _vt1325 = vstr_clone(v_url);
int64_t v___u = vsi_get_or_insert(&v_seen__urls, _vt1325);
vstr_free(&_vt1325);
v_count += ((int64_t)((int32_t)1));
VStr _vt1326 = (VStr){0};
if (((vstr_len(v_title)) > ((0LL)))) {
_vt1326 = v_title;
v_title.s = NULL;
} else {
VStr _vt1327 = vstr_clone(v_url);
_vt1326 = _vt1327;
_vt1327.s = NULL;
vstr_free(&_vt1327);
}
VStr v_heading = _vt1326;
_vt1326.s = NULL;
vstr_free(&_vt1326);
VStr _vt1328 = vstr_from_bytes("", 0);
VStr _vt1329 = vstr_clone(v_sections);
VStr _vt1330 = vstr_concat(_vt1328, _vt1329);
VStr _vt1331 = vstr_from_bytes("\n## ", 4);
VStr _vt1332 = vstr_concat(_vt1330, _vt1331);
VStr _vt1333 = vstr_clone(v_heading);
VStr _vt1334 = vstr_concat(_vt1332, _vt1333);
VStr _vt1335 = vstr_from_bytes("\nSource: ", 9);
VStr _vt1336 = vstr_concat(_vt1334, _vt1335);
VStr _vt1337 = vstr_clone(v_url);
VStr _vt1338 = vstr_concat(_vt1336, _vt1337);
VStr _vt1339 = vstr_from_bytes("\n", 1);
VStr _vt1340 = vstr_concat(_vt1338, _vt1339);
VStr _vt1341 = _vt1340;
_vt1340.s = NULL;
vstr_free(&_vt1340);
vstr_free(&_vt1339);
vstr_free(&_vt1338);
vstr_free(&_vt1337);
vstr_free(&_vt1336);
vstr_free(&_vt1335);
vstr_free(&_vt1334);
vstr_free(&_vt1333);
vstr_free(&_vt1332);
vstr_free(&_vt1331);
vstr_free(&_vt1330);
vstr_free(&_vt1329);
vstr_free(&_vt1328);
vstr_free(&v_sections);
v_sections = _vt1341;
if (((vstr_len(v_excerpt)) > ((0LL)))) {
VStr _vt1342 = vstr_clone(v_excerpt);
VOption_Int64 _vt1343 = vsi_get(&v_seen__excerpts, _vt1342);
int _vt1344 = (int){0};
if ((_vt1343.tag == 0)) {
_vt1344 = 0;
goto _vt1345;
}
if ((_vt1343.tag == 1)) {
_vt1344 = 1;
goto _vt1345;
}
{ fprintf(stderr, "non-exhaustive match\n"); abort(); }
_vt1345:;
int v_is__new__ex = _vt1344;
vstr_free(&_vt1342);
if (v_is__new__ex) {
VStr _vt1346 = vstr_clone(v_excerpt);
int64_t v___e = vsi_get_or_insert(&v_seen__excerpts, _vt1346);
vstr_free(&_vt1346);
VStr _vt1347 = vstr_from_bytes("", 0);
VStr _vt1348 = vstr_clone(v_sections);
VStr _vt1349 = vstr_concat(_vt1347, _vt1348);
VStr _vt1350 = vstr_from_bytes("\n", 1);
VStr _vt1351 = vstr_concat(_vt1349, _vt1350);
VStr _vt1352 = vstr_clone(v_excerpt);
VStr _vt1353 = vstr_concat(_vt1351, _vt1352);
VStr _vt1354 = vstr_from_bytes("\n", 1);
VStr _vt1355 = vstr_concat(_vt1353, _vt1354);
VStr _vt1356 = _vt1355;
_vt1355.s = NULL;
vstr_free(&_vt1355);
vstr_free(&_vt1354);
vstr_free(&_vt1353);
vstr_free(&_vt1352);
vstr_free(&_vt1351);
vstr_free(&_vt1350);
vstr_free(&_vt1349);
vstr_free(&_vt1348);
vstr_free(&_vt1347);
vstr_free(&v_sections);
v_sections = _vt1356;
}
}
vstr_free(&v_heading);
}
vstr_free(&v_excerpt);
vstr_free(&v_url);
vstr_free(&v_title);
}
v_drop_Vec_String(&v_cols);
}
vstr_free(&v_line);
}
}
VStr _vt1357 = vstr_from_bytes("trail", 5);
Vstd_provenance__Provenance _vt1358 = v_std_provenance___provenance__of__text_a2_fn(_vt1357, v_serialized__entries);
Vstd_provenance__Provenance v_prov = _vt1358;
v_serialized__entries.s = NULL;
_vt1357.s = NULL;
_vt1358.v_source.s = NULL;
_vt1358.v_ops.data = NULL;
_vt1358.v_ops.len = 0;
v_drop_std_provenance__Provenance(&_vt1358);
vstr_free(&_vt1357);
VStr _vt1359 = vstr_from_bytes("# ", 2);
VStr _vt1360 = vstr_clone(v_trail__title);
VStr _vt1361 = vstr_concat(_vt1359, _vt1360);
VStr _vt1362 = vstr_from_bytes("\n\n- Sources: ", 13);
VStr _vt1363 = vstr_concat(_vt1361, _vt1362);
VStr _vt1364 = vstr_from_i64(v_count);
VStr _vt1365 = vstr_concat(_vt1363, _vt1364);
VStr _vt1366 = vstr_from_bytes("\n- Digest: ", 11);
VStr _vt1367 = vstr_concat(_vt1365, _vt1366);
VStr _vt1368 = vstr_from_i64(v_prov.v_hash);
VStr _vt1369 = vstr_concat(_vt1367, _vt1368);
VStr _vt1370 = vstr_from_bytes("\n", 1);
VStr _vt1371 = vstr_concat(_vt1369, _vt1370);
VStr _vt1372 = vstr_clone(v_sections);
VStr _vt1373 = vstr_concat(_vt1371, _vt1372);
VStr _vt1374 = _vt1373;
_vt1373.s = NULL;
vstr_free(&_vt1373);
vstr_free(&_vt1372);
vstr_free(&_vt1371);
vstr_free(&_vt1370);
vstr_free(&_vt1369);
vstr_free(&_vt1368);
vstr_free(&_vt1367);
vstr_free(&_vt1366);
vstr_free(&_vt1365);
vstr_free(&_vt1364);
vstr_free(&_vt1363);
vstr_free(&_vt1362);
vstr_free(&_vt1361);
vstr_free(&_vt1360);
vstr_free(&_vt1359);
v_drop_std_provenance__Provenance(&v_prov);
v_drop_Vec_String(&_vt1305);
vstr_free(&v_sections);
v_drop_StringIndex_(&v_seen__excerpts);
v_drop_StringIndex_(&v_seen__urls);
v_drop_Vec_String(&v_lines);
vstr_free(&v_serialized__entries);
vstr_free(&v_trail__title);
return _vt1374;
v_drop_std_provenance__Provenance(&v_prov);
v_drop_Vec_String(&_vt1305);
vstr_free(&v_sections);
v_drop_StringIndex_(&v_seen__excerpts);
v_drop_StringIndex_(&v_seen__urls);
v_drop_Vec_String(&v_lines);
vstr_free(&v_serialized__entries);
vstr_free(&v_trail__title);
{ fprintf(stderr, "missing return\n"); abort(); }
}

