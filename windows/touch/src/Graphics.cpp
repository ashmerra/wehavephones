#include "Graphics.h"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>

#pragma comment(lib, "d2d1.lib")
#pragma comment(lib, "dwrite.lib")

namespace touch {

static const float PI_F = 3.14159265358979f;

void RectF::unite(const RectF& o) {
    if (o.isEmpty()) return;
    if (isEmpty()) { *this = o; return; }
    left = std::min(left, o.left); top = std::min(top, o.top);
    right = std::max(right, o.right); bottom = std::max(bottom, o.bottom);
}

bool RectF::intersect(const RectF& o) {
    if (!intersects(*this, o)) return false;
    left = std::max(left, o.left); top = std::max(top, o.top);
    right = std::min(right, o.right); bottom = std::min(bottom, o.bottom);
    return true;
}

static D2D1_COLOR_F color(uint32_t argb, float alpha = 1) {
    return D2D1::ColorF(((argb >> 16) & 0xFF) / 255.f, ((argb >> 8) & 0xFF) / 255.f, (argb & 0xFF) / 255.f,
                        ((argb >> 24) & 0xFF) / 255.f * alpha);
}

static D2D1_RECT_F d2d(const RectF& r) { return D2D1::RectF(r.left, r.top, r.right, r.bottom); }

bool Canvas::init() {
    if (FAILED(D2D1CreateFactory(D2D1_FACTORY_TYPE_SINGLE_THREADED, factory.GetAddressOf()))) return false;
    if (FAILED(DWriteCreateFactory(DWRITE_FACTORY_TYPE_SHARED, __uuidof(IDWriteFactory),
                                   reinterpret_cast<IUnknown**>(write.GetAddressOf())))) return false;
    // Software rendering keeps the GPU for the game and the stream encoder. The overlay draws little.
    D2D1_RENDER_TARGET_PROPERTIES props = D2D1::RenderTargetProperties(
        D2D1_RENDER_TARGET_TYPE_SOFTWARE, D2D1::PixelFormat(DXGI_FORMAT_B8G8R8A8_UNORM, D2D1_ALPHA_MODE_PREMULTIPLIED));
    if (FAILED(factory->CreateDCRenderTarget(&props, target.GetAddressOf()))) return false;
    target->SetTextAntialiasMode(D2D1_TEXT_ANTIALIAS_MODE_GRAYSCALE);
    if (FAILED(target->CreateSolidColorBrush(D2D1::ColorF(0), solid.GetAddressOf()))) return false;
    memDc = CreateCompatibleDC(nullptr);
    return memDc != nullptr;
}

bool Canvas::resize(int width, int height) {
    width = std::max(1, width);
    height = std::max(1, height);
    if (width == width_ && height == height_ && bitmap) return true;
    if (bitmap) {
        SelectObject(memDc, previous);
        DeleteObject(bitmap);
        bitmap = nullptr;
    }
    BITMAPINFO info{};
    info.bmiHeader = {sizeof(BITMAPINFOHEADER), width, -height, 1, 32, BI_RGB};
    bitmap = CreateDIBSection(memDc, &info, DIB_RGB_COLORS, reinterpret_cast<void**>(&bits), nullptr, 0);
    if (!bitmap) return false;
    previous = SelectObject(memDc, bitmap);
    width_ = width;
    height_ = height;
    return true;
}

bool Canvas::begin(const RECT* area) {
    // Binding only the changed area keeps a small update from rasterizing and copying the whole
    // screen, which takes most of a frame at tablet resolutions.
    RECT rc = area ? *area : RECT{0, 0, width_, height_};
    if (FAILED(target->BindDC(memDc, &rc))) return false;
    target->BeginDraw();
    target->SetTransform(D2D1::Matrix3x2F::Translation((float)-rc.left, (float)-rc.top));
    return true;
}

void Canvas::end() {
    target->EndDraw();
    GdiFlush();
}

ID2D1SolidColorBrush* Canvas::brush(uint32_t argb, float alpha) {
    solid->SetColor(color(argb, alpha));
    return solid.Get();
}

ComPtr<ID2D1LinearGradientBrush> Canvas::gradient(float top, float bottom, uint32_t topColor, uint32_t bottomColor, float alpha) {
    D2D1_GRADIENT_STOP stops[2] = {{0, color(topColor, alpha)}, {1, color(bottomColor, alpha)}};
    ComPtr<ID2D1GradientStopCollection> collection;
    ComPtr<ID2D1LinearGradientBrush> result;
    if (FAILED(target->CreateGradientStopCollection(stops, 2, collection.GetAddressOf()))) return nullptr;
    target->CreateLinearGradientBrush(D2D1::LinearGradientBrushProperties(D2D1::Point2F(0, top), D2D1::Point2F(0, bottom)),
                                      collection.Get(), result.GetAddressOf());
    return result;
}

void Canvas::clear(uint32_t argb) { target->Clear(color(argb)); }

void Canvas::fillRect(const RectF& r, uint32_t argb) { target->FillRectangle(d2d(r), brush(argb)); }

void Canvas::fillRoundRect(const RectF& r, float radius, uint32_t argb) {
    target->FillRoundedRectangle(D2D1::RoundedRect(d2d(r), radius, radius), brush(argb));
}

void Canvas::fillRoundRectGradient(const RectF& r, float radius, uint32_t top, uint32_t bottom, float alpha) {
    auto g = gradient(r.top, r.bottom, top, bottom, alpha);
    if (g) target->FillRoundedRectangle(D2D1::RoundedRect(d2d(r), radius, radius), g.Get());
}

void Canvas::strokeRoundRect(const RectF& r, float radius, uint32_t argb, float width) {
    target->DrawRoundedRectangle(D2D1::RoundedRect(d2d(r), radius, radius), brush(argb), width);
}

void Canvas::fillCircle(float cx, float cy, float r, uint32_t argb) {
    target->FillEllipse(D2D1::Ellipse(D2D1::Point2F(cx, cy), r, r), brush(argb));
}

void Canvas::fillCircleGradient(float cx, float cy, float r, uint32_t top, uint32_t bottom) {
    auto g = gradient(cy - r, cy + r, top, bottom, 1);
    if (g) target->FillEllipse(D2D1::Ellipse(D2D1::Point2F(cx, cy), r, r), g.Get());
}

void Canvas::strokeCircle(float cx, float cy, float r, uint32_t argb, float width) {
    target->DrawEllipse(D2D1::Ellipse(D2D1::Point2F(cx, cy), r, r), brush(argb), width);
}

void Canvas::strokeOval(const RectF& r, uint32_t argb, float width) {
    target->DrawEllipse(D2D1::Ellipse(D2D1::Point2F(r.centerX(), r.centerY()), r.width() / 2, r.height() / 2), brush(argb), width);
}

static ComPtr<ID2D1StrokeStyle> roundCaps(ID2D1Factory* factory) {
    ComPtr<ID2D1StrokeStyle> style;
    factory->CreateStrokeStyle(D2D1::StrokeStyleProperties(D2D1_CAP_STYLE_ROUND, D2D1_CAP_STYLE_ROUND, D2D1_CAP_STYLE_ROUND),
                               nullptr, 0, style.GetAddressOf());
    return style;
}

void Canvas::strokeArc(float cx, float cy, float r, float startDegrees, float sweepDegrees, uint32_t argb, float width) {
    if (sweepDegrees <= 0) return;
    auto caps = roundCaps(factory.Get());
    if (sweepDegrees >= 359.9f) {
        target->DrawEllipse(D2D1::Ellipse(D2D1::Point2F(cx, cy), r, r), brush(argb), width, caps.Get());
        return;
    }
    float a0 = startDegrees * PI_F / 180, a1 = (startDegrees + sweepDegrees) * PI_F / 180;
    ComPtr<ID2D1PathGeometry> path;
    ComPtr<ID2D1GeometrySink> sink;
    if (FAILED(factory->CreatePathGeometry(path.GetAddressOf())) || FAILED(path->Open(sink.GetAddressOf()))) return;
    sink->BeginFigure(D2D1::Point2F(cx + r * std::cos(a0), cy + r * std::sin(a0)), D2D1_FIGURE_BEGIN_HOLLOW);
    sink->AddArc(D2D1::ArcSegment(D2D1::Point2F(cx + r * std::cos(a1), cy + r * std::sin(a1)), D2D1::SizeF(r, r), 0,
                                  D2D1_SWEEP_DIRECTION_CLOCKWISE, sweepDegrees > 180 ? D2D1_ARC_SIZE_LARGE : D2D1_ARC_SIZE_SMALL));
    sink->EndFigure(D2D1_FIGURE_END_OPEN);
    sink->Close();
    target->DrawGeometry(path.Get(), brush(argb), width, caps.Get());
}

static ComPtr<ID2D1StrokeStyle> dashes(ID2D1Factory* factory, float width, float dash, float gap) {
    ComPtr<ID2D1StrokeStyle> style;
    float pattern[2] = {dash / std::max(.01f, width), gap / std::max(.01f, width)};
    factory->CreateStrokeStyle(D2D1::StrokeStyleProperties(D2D1_CAP_STYLE_FLAT, D2D1_CAP_STYLE_FLAT, D2D1_CAP_STYLE_FLAT,
                                                           D2D1_LINE_JOIN_MITER, 10, D2D1_DASH_STYLE_CUSTOM, 0),
                               pattern, 2, style.GetAddressOf());
    return style;
}

void Canvas::line(float x1, float y1, float x2, float y2, uint32_t argb, float width, float dash, float gap) {
    ComPtr<ID2D1StrokeStyle> style;
    if (dash > 0) style = dashes(factory.Get(), width, dash, gap);
    target->DrawLine(D2D1::Point2F(x1, y1), D2D1::Point2F(x2, y2), brush(argb), width, style.Get());
}

void Canvas::dashedRoundRect(const RectF& r, float radius, uint32_t argb, float width, float dash, float gap) {
    auto style = dashes(factory.Get(), width, dash, gap);
    target->DrawRoundedRectangle(D2D1::RoundedRect(d2d(r), radius, radius), brush(argb), width, style.Get());
}

void Canvas::fillTriangle(float x1, float y1, float x2, float y2, float x3, float y3, uint32_t argb) {
    ComPtr<ID2D1PathGeometry> path;
    ComPtr<ID2D1GeometrySink> sink;
    if (FAILED(factory->CreatePathGeometry(path.GetAddressOf())) || FAILED(path->Open(sink.GetAddressOf()))) return;
    sink->BeginFigure(D2D1::Point2F(x1, y1), D2D1_FIGURE_BEGIN_FILLED);
    D2D1_POINT_2F points[2] = {D2D1::Point2F(x2, y2), D2D1::Point2F(x3, y3)};
    sink->AddLines(points, 2);
    sink->EndFigure(D2D1_FIGURE_END_CLOSED);
    sink->Close();
    target->FillGeometry(path.Get(), brush(argb));
}

// --- SVG path data, as Android vector drawables use it ----------------------------------------

namespace {
class PathParser {
public:
    PathParser(const char* data, ID2D1GeometrySink* sink) : p(data), sink(sink) {}

    void run() {
        char command = 0;
        while (skip(), *p) {
            if (std::isalpha((unsigned char)*p)) command = *p++;
            else if (!command) return;
            if (!apply(command)) return;
            // Repeated coordinates after a moveto are linetos.
            if (command == 'M') command = 'L';
            else if (command == 'm') command = 'l';
            else if (command == 'Z' || command == 'z') command = 0;
        }
        if (open) sink->EndFigure(D2D1_FIGURE_END_OPEN);
    }

private:
    void skip() { while (*p && (std::isspace((unsigned char)*p) || *p == ',')) p++; }
    bool number(float& out) {
        skip();
        const char* start = p;
        if (*p == '+' || *p == '-') p++;
        bool dot = false, digits = false;
        while (std::isdigit((unsigned char)*p) || (*p == '.' && !dot)) {
            if (*p == '.') dot = true;
            else digits = true;
            p++;
        }
        if ((*p == 'e' || *p == 'E') && digits) {
            p++;
            if (*p == '+' || *p == '-') p++;
            while (std::isdigit((unsigned char)*p)) p++;
        }
        if (!digits) { p = start; return false; }
        out = std::strtof(std::string(start, p).c_str(), nullptr);
        return true;
    }
    bool flag(bool& out) {
        skip();
        if (*p != '0' && *p != '1') return false;
        out = *p++ == '1';
        return true;
    }
    void begin() {
        if (!open) {
            sink->BeginFigure(D2D1::Point2F(cx, cy), D2D1_FIGURE_BEGIN_FILLED);
            open = true;
        }
    }
    bool apply(char command) {
        bool relative = std::islower((unsigned char)command);
        char c = (char)std::toupper((unsigned char)command);
        float ox = relative ? cx : 0, oy = relative ? cy : 0;
        float a, b, c1, d, e, f;
        switch (c) {
            case 'M':
                if (!number(a) || !number(b)) return false;
                if (open) sink->EndFigure(D2D1_FIGURE_END_OPEN);
                open = false;
                cx = startX = ox + a;
                cy = startY = oy + b;
                begin();
                lastControl = 0;
                return true;
            case 'L':
                if (!number(a) || !number(b)) return false;
                begin();
                cx = ox + a; cy = oy + b;
                sink->AddLine(D2D1::Point2F(cx, cy));
                lastControl = 0;
                return true;
            case 'H':
                if (!number(a)) return false;
                begin();
                cx = (relative ? cx : 0) + a;
                sink->AddLine(D2D1::Point2F(cx, cy));
                lastControl = 0;
                return true;
            case 'V':
                if (!number(a)) return false;
                begin();
                cy = (relative ? cy : 0) + a;
                sink->AddLine(D2D1::Point2F(cx, cy));
                lastControl = 0;
                return true;
            case 'C':
                if (!number(a) || !number(b) || !number(c1) || !number(d) || !number(e) || !number(f)) return false;
                begin();
                sink->AddBezier(D2D1::BezierSegment(D2D1::Point2F(ox + a, oy + b), D2D1::Point2F(ox + c1, oy + d),
                                                    D2D1::Point2F(ox + e, oy + f)));
                qx = ox + c1; qy = oy + d; lastControl = 'C';
                cx = ox + e; cy = oy + f;
                return true;
            case 'S': {
                if (!number(c1) || !number(d) || !number(e) || !number(f)) return false;
                begin();
                float x1 = lastControl == 'C' ? 2 * cx - qx : cx, y1 = lastControl == 'C' ? 2 * cy - qy : cy;
                sink->AddBezier(D2D1::BezierSegment(D2D1::Point2F(x1, y1), D2D1::Point2F(ox + c1, oy + d),
                                                    D2D1::Point2F(ox + e, oy + f)));
                qx = ox + c1; qy = oy + d; lastControl = 'C';
                cx = ox + e; cy = oy + f;
                return true;
            }
            case 'Q':
                if (!number(a) || !number(b) || !number(c1) || !number(d)) return false;
                begin();
                sink->AddQuadraticBezier(D2D1::QuadraticBezierSegment(D2D1::Point2F(ox + a, oy + b), D2D1::Point2F(ox + c1, oy + d)));
                qx = ox + a; qy = oy + b; lastControl = 'Q';
                cx = ox + c1; cy = oy + d;
                return true;
            case 'T': {
                if (!number(c1) || !number(d)) return false;
                begin();
                float x1 = lastControl == 'Q' ? 2 * cx - qx : cx, y1 = lastControl == 'Q' ? 2 * cy - qy : cy;
                sink->AddQuadraticBezier(D2D1::QuadraticBezierSegment(D2D1::Point2F(x1, y1), D2D1::Point2F(ox + c1, oy + d)));
                qx = x1; qy = y1; lastControl = 'Q';
                cx = ox + c1; cy = oy + d;
                return true;
            }
            case 'A': {
                bool large, sweep;
                if (!number(a) || !number(b) || !number(c1) || !flag(large) || !flag(sweep) || !number(e) || !number(f)) return false;
                begin();
                // SVG's endpoint arc parameters are Direct2D's arc segment.
                sink->AddArc(D2D1::ArcSegment(D2D1::Point2F(ox + e, oy + f), D2D1::SizeF(std::fabs(a), std::fabs(b)), c1,
                                              sweep ? D2D1_SWEEP_DIRECTION_CLOCKWISE : D2D1_SWEEP_DIRECTION_COUNTER_CLOCKWISE,
                                              large ? D2D1_ARC_SIZE_LARGE : D2D1_ARC_SIZE_SMALL));
                cx = ox + e; cy = oy + f;
                lastControl = 0;
                return true;
            }
            case 'Z':
                if (open) sink->EndFigure(D2D1_FIGURE_END_CLOSED);
                open = false;
                cx = startX; cy = startY;
                lastControl = 0;
                return true;
        }
        return false;
    }

    const char* p;
    ID2D1GeometrySink* sink;
    bool open = false;
    float cx = 0, cy = 0, startX = 0, startY = 0, qx = 0, qy = 0;
    char lastControl = 0;
};
}  // namespace

ComPtr<ID2D1PathGeometry> Canvas::geometry(const char* data, bool evenOdd) {
    auto it = geometries.find(data);
    if (it != geometries.end()) return it->second;
    ComPtr<ID2D1PathGeometry> path;
    ComPtr<ID2D1GeometrySink> sink;
    if (SUCCEEDED(factory->CreatePathGeometry(path.GetAddressOf())) && SUCCEEDED(path->Open(sink.GetAddressOf()))) {
        sink->SetFillMode(evenOdd ? D2D1_FILL_MODE_ALTERNATE : D2D1_FILL_MODE_WINDING);
        PathParser(data, sink.Get()).run();
        sink->Close();
    }
    geometries[data] = path;
    return path;
}

void Canvas::icon(Icon icon, float cx, float cy, float size, uint32_t tint, float alpha) {
    const IconDef& def = kIcons[(int)icon];
    D2D1_MATRIX_3X2_F saved;
    target->GetTransform(&saved);
    D2D1::Matrix3x2F place = D2D1::Matrix3x2F::Scale(size / def.viewportWidth, size / def.viewportHeight)
                             * D2D1::Matrix3x2F::Translation(cx - size / 2, cy - size / 2) * *D2D1::Matrix3x2F::ReinterpretBaseType(&saved);
    for (int i = 0; i < def.count; i++) {
        const IconPath& path = def.paths[i];
        auto geo = geometry(path.data, path.evenOdd);
        if (!geo) continue;
        D2D1::Matrix3x2F transform = place;
        if (path.rotation != 0)
            transform = D2D1::Matrix3x2F::Rotation(path.rotation, D2D1::Point2F(path.pivotX, path.pivotY)) * place;
        target->SetTransform(transform);
        if (path.stroke && path.strokeWidth > 0) {
            ComPtr<ID2D1StrokeStyle> style;
            factory->CreateStrokeStyle(D2D1::StrokeStyleProperties(D2D1_CAP_STYLE_ROUND, D2D1_CAP_STYLE_ROUND, D2D1_CAP_STYLE_ROUND,
                                                                   D2D1_LINE_JOIN_ROUND), nullptr, 0, style.GetAddressOf());
            target->DrawGeometry(geo.Get(), brush(tint ? tint : path.stroke, alpha), path.strokeWidth, style.Get());
        }
        if (path.fill) target->FillGeometry(geo.Get(), brush(tint ? tint : path.fill, alpha));
    }
    target->SetTransform(saved);
}

// --- Text ------------------------------------------------------------------------------------

static DWRITE_FONT_WEIGHT dwriteWeight(Weight weight) {
    switch (weight) {
        case Weight::Bold: return DWRITE_FONT_WEIGHT_BOLD;
        case Weight::Black: return DWRITE_FONT_WEIGHT_BLACK;
        default: return DWRITE_FONT_WEIGHT_SEMI_BOLD;
    }
}

IDWriteTextFormat* Canvas::format(float size, Weight weight) {
    auto key = std::make_pair((int)std::lround(size * 10), (int)weight);
    auto it = formats.find(key);
    if (it != formats.end()) return it->second.Get();
    ComPtr<IDWriteTextFormat> created;
    write->CreateTextFormat(L"Segoe UI", nullptr, dwriteWeight(weight), DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL,
                            std::max(1.f, size), L"en-us", created.GetAddressOf());
    formats[key] = created;
    return created.Get();
}

FontMetrics Canvas::metrics(float size, Weight weight) {
    static std::map<int, DWRITE_FONT_METRICS> cache;
    auto it = cache.find((int)weight);
    if (it == cache.end()) {
        DWRITE_FONT_METRICS m{};
        m.designUnitsPerEm = 2048; m.ascent = 2210; m.descent = 514;
        ComPtr<IDWriteFontCollection> fonts;
        UINT32 index;
        BOOL exists = FALSE;
        if (SUCCEEDED(write->GetSystemFontCollection(fonts.GetAddressOf())) && SUCCEEDED(fonts->FindFamilyName(L"Segoe UI", &index, &exists))
            && exists) {
            ComPtr<IDWriteFontFamily> family;
            ComPtr<IDWriteFont> font;
            if (SUCCEEDED(fonts->GetFontFamily(index, family.GetAddressOf()))
                && SUCCEEDED(family->GetFirstMatchingFont(dwriteWeight(weight), DWRITE_FONT_STRETCH_NORMAL, DWRITE_FONT_STYLE_NORMAL,
                                                          font.GetAddressOf())))
                font->GetMetrics(&m);
        }
        it = cache.emplace((int)weight, m).first;
    }
    float unit = size / it->second.designUnitsPerEm;
    return FontMetrics{-it->second.ascent * unit, it->second.descent * unit};
}

float Canvas::measure(const std::wstring& text, float size, Weight weight) {
    ComPtr<IDWriteTextLayout> layout;
    if (FAILED(write->CreateTextLayout(text.c_str(), (UINT32)text.size(), format(size, weight), 100000, 100000, layout.GetAddressOf())))
        return 0;
    DWRITE_TEXT_METRICS m{};
    layout->GetMetrics(&m);
    return m.widthIncludingTrailingWhitespace;
}

void Canvas::text(const std::wstring& text, float x, float baseline, float size, Weight weight, uint32_t argb, Align align) {
    ComPtr<IDWriteTextLayout> layout;
    if (FAILED(write->CreateTextLayout(text.c_str(), (UINT32)text.size(), format(size, weight), 100000, 100000, layout.GetAddressOf())))
        return;
    layout->SetWordWrapping(DWRITE_WORD_WRAPPING_NO_WRAP);
    DWRITE_TEXT_METRICS m{};
    layout->GetMetrics(&m);
    DWRITE_LINE_METRICS line{};
    UINT32 lines = 0;
    layout->GetLineMetrics(&line, 1, &lines);
    float width = m.widthIncludingTrailingWhitespace;
    float left = align == Align::Center ? x - width / 2 : align == Align::Right ? x - width : x;
    target->DrawTextLayout(D2D1::Point2F(left, baseline - line.baseline), layout.Get(), brush(argb),
                           D2D1_DRAW_TEXT_OPTIONS_NO_SNAP);
}

float Canvas::textBox(const std::wstring& text, const RectF& box, float size, Weight weight, uint32_t argb, Align align,
                      bool centerV, int maxLines) {
    ComPtr<IDWriteTextLayout> layout;
    if (FAILED(write->CreateTextLayout(text.c_str(), (UINT32)text.size(), format(size, weight), std::max(1.f, box.width()),
                                       100000, layout.GetAddressOf())))
        return 0;
    layout->SetTextAlignment(align == Align::Center ? DWRITE_TEXT_ALIGNMENT_CENTER
                             : align == Align::Right ? DWRITE_TEXT_ALIGNMENT_TRAILING : DWRITE_TEXT_ALIGNMENT_LEADING);
    layout->SetWordWrapping(DWRITE_WORD_WRAPPING_WRAP);
    DWRITE_TEXT_METRICS m{};
    layout->GetMetrics(&m);
    float height = m.height;
    if (maxLines > 0 && m.lineCount > (UINT32)maxLines) {
        std::vector<DWRITE_LINE_METRICS> lines(m.lineCount);
        UINT32 count = 0;
        layout->GetLineMetrics(lines.data(), (UINT32)lines.size(), &count);
        height = 0;
        for (int i = 0; i < maxLines; i++) height += lines[i].height;
        layout->SetMaxHeight(height);
        DWRITE_TRIMMING trimming{DWRITE_TRIMMING_GRANULARITY_CHARACTER, 0, 0};
        ComPtr<IDWriteInlineObject> ellipsis;
        write->CreateEllipsisTrimmingSign(format(size, weight), ellipsis.GetAddressOf());
        layout->SetTrimming(&trimming, ellipsis.Get());
    }
    float top = centerV ? box.top + (box.height() - height) / 2 : box.top;
    target->DrawTextLayout(D2D1::Point2F(box.left, top), layout.Get(), brush(argb), D2D1_DRAW_TEXT_OPTIONS_CLIP);
    return height;
}

void Canvas::pushOpacity(const RectF& bounds, float opacity) {
    ComPtr<ID2D1Layer> layer;
    target->CreateLayer(nullptr, layer.GetAddressOf());
    D2D1_RECT_F content = bounds.isEmpty() ? D2D1::InfiniteRect() : d2d(bounds);
    target->PushLayer(D2D1::LayerParameters(content, nullptr, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE, D2D1::IdentityMatrix(), opacity),
                      layer.Get());
    layers.push_back(layer);
}

void Canvas::popOpacity() {
    if (layers.empty()) return;
    target->PopLayer();
    layers.pop_back();
}

// --- Layered output ----------------------------------------------------------------------------

void LayeredSurface::punch(Canvas& canvas, RECT& dirty) {
    uint32_t* bits = canvas.pixels();
    for (int y = holeY - HOLE; y <= holeY + HOLE; y++) {
        for (int x = holeX - HOLE; x <= holeX + HOLE; x++) {
            if (x < 0 || y < 0 || x >= canvas.width() || y >= canvas.height()) continue;
            int index = y * canvas.width() + x;
            saved.emplace_back(index, bits[index]);
            bits[index] = 0;
            dirty.left = std::min<LONG>(dirty.left, x);
            dirty.top = std::min<LONG>(dirty.top, y);
            dirty.right = std::max<LONG>(dirty.right, x + 1);
            dirty.bottom = std::max<LONG>(dirty.bottom, y + 1);
        }
    }
}

void LayeredSurface::restore(Canvas& canvas, RECT& dirty) {
    uint32_t* bits = canvas.pixels();
    int width = canvas.width();
    for (auto& pixel : saved) {
        if (pixel.first >= width * canvas.height()) continue;
        bits[pixel.first] = pixel.second;
        int x = pixel.first % width, y = pixel.first / width;
        dirty.left = std::min<LONG>(dirty.left, x);
        dirty.top = std::min<LONG>(dirty.top, y);
        dirty.right = std::max<LONG>(dirty.right, x + 1);
        dirty.bottom = std::max<LONG>(dirty.bottom, y + 1);
    }
    saved.clear();
}

void LayeredSurface::upload(HWND hwnd, Canvas& canvas, const RECT* dirty) {
    POINT source{0, 0};
    SIZE size{canvas.width(), canvas.height()};
    BLENDFUNCTION blend{AC_SRC_OVER, 0, 255, AC_SRC_ALPHA};
    UPDATELAYEREDWINDOWINFO info{sizeof(info)};
    info.hdcSrc = canvas.dc();
    info.pptDst = &origin;
    info.psize = &size;
    info.pptSrc = &source;
    info.pblend = &blend;
    info.dwFlags = ULW_ALPHA;
    info.prcDirty = dirty;
    UpdateLayeredWindowIndirect(hwnd, &info);
}

void LayeredSurface::present(HWND hwnd, Canvas& canvas, POINT screenOrigin) {
    origin = screenOrigin;
    // A fresh render replaced every pixel, including the old hole.
    saved.clear();
    RECT dirty{canvas.width(), canvas.height(), 0, 0};
    punch(canvas, dirty);
    upload(hwnd, canvas, nullptr);
}

void LayeredSurface::presentArea(HWND hwnd, Canvas& canvas, const RECT& area) {
    // The area was drawn again over the hole. Keep the new pixels for later and open it again.
    uint32_t* bits = canvas.pixels();
    int width = canvas.width();
    for (auto& pixel : saved) {
        int x = pixel.first % width, y = pixel.first / width;
        if (x < area.left || x >= area.right || y < area.top || y >= area.bottom) continue;
        pixel.second = bits[pixel.first];
        bits[pixel.first] = 0;
    }
    upload(hwnd, canvas, &area);
}

void LayeredSurface::moveHole(HWND hwnd, Canvas& canvas, int x, int y) {
    if (x == holeX && y == holeY) return;
    RECT dirty{canvas.width(), canvas.height(), 0, 0};
    restore(canvas, dirty);
    holeX = x;
    holeY = y;
    punch(canvas, dirty);
    if (dirty.right > dirty.left && dirty.bottom > dirty.top) upload(hwnd, canvas, &dirty);
}

}  // namespace touch
