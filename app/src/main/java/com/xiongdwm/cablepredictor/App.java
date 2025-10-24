package com.xiongdwm.cablepredictor;

public class App {

    public static class CableSagCalculator {

        // public static double calculateCableLength(double span, double sag) {
        //     if (sag <= 1e-12) return span;
        //     double a = (span * span) / (8.0 * sag);
        //     return 2.0 * a * Math.sinh(span / (2.0 * a));
        // }

        public static class TowerCoord { public final double lat; public final double lon; public TowerCoord(double lat, double lon) { this.lat = lat; this.lon = lon; } @Override public String toString() { return String.format("(%.6f, %.6f)", lat, lon); } }

        public static class FaultLocation {
            public final int spanIndex;
            public final int assignedTowerIndex;
            public final double offsetAlongSpan;
            public final double remainingCableInSpan;
            public final boolean atTowerOrCoil;
            public final double latitude;
            public final double longitude;
            public FaultLocation(int spanIndex, int assignedTowerIndex, double offsetAlongSpan, double remainingCableInSpan, boolean atTowerOrCoil, double latitude, double longitude) {
                this.spanIndex = spanIndex; this.assignedTowerIndex = assignedTowerIndex; this.offsetAlongSpan = offsetAlongSpan; this.remainingCableInSpan = remainingCableInSpan; this.atTowerOrCoil = atTowerOrCoil; this.latitude = latitude; this.longitude = longitude;
            }
            
            @Override 
            public String toString() {
                if (atTowerOrCoil) {
                    return String.format("故障归属: 塔 %d（塔处/盘留），段=%d，经纬=%.6f, %.6f，推断前段盘留=%.2f m", assignedTowerIndex, spanIndex, latitude, longitude, remainingCableInSpan);
                }
                return String.format("故障位于段 %d（塔 %d->%d），归属塔 %d，距前塔水平偏移=%.2f m，经纬=%.6f, %.6f，推断前段中有盘留，或是垂幅异常=%.2f m", spanIndex, assignedTowerIndex, assignedTowerIndex + 1, assignedTowerIndex, offsetAlongSpan, latitude, longitude, remainingCableInSpan);
            }
        }

        public static class LocateResult { public final FaultLocation location; public final double totalHorizontalLength; public final double totalArcLength; public final double globalSagRatio; public LocateResult(FaultLocation location, double totalHorizontalLength, double totalArcLength, double globalSagRatio) { this.location = location; this.totalHorizontalLength = totalHorizontalLength; this.totalArcLength = totalArcLength; this.globalSagRatio = globalSagRatio; } }

        public static double haversineDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
            double R = 6371000.0; double rad = Math.PI / 180.0; double dLat = (lat2 - lat1) * rad; double dLon = (lon2 - lon1) * rad; double a = Math.sin(dLat/2.0)*Math.sin(dLat/2.0) + Math.cos(lat1*rad)*Math.cos(lat2*rad)*Math.sin(dLon/2.0)*Math.sin(dLon/2.0); double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a)); return R * c;
        }

        // Precise: given horizontal span L and sag (max vertical deflection) solve for catenary parameter a
        // sag = a * (cosh(L/(2a)) - 1). Use numeric solve (Newton or bisection) for a, then compute arc length s = 2a sinh(L/(2a)).
        private static double solveAFromSag(double L, double sag) {
            if (sag <= 0) return Double.POSITIVE_INFINITY; // degenerate: zero sag => infinite a -> straight line
            // We'll solve for a in (eps, Amax). Choose bounds: a_low small, a_high large.
            double eps = 1e-12;
            double a_low = 1e-12;
            double a_high = Math.max(1.0, L*L/(8.0*sag+1e-12)); // heuristic upper bound
            // Ensure function f(a) = a*(cosh(L/(2a)) - 1) - sag changes sign on [a_low, a_high]
            java.util.function.DoubleUnaryOperator f = (a) -> a*(Math.cosh(L/(2.0*a)) - 1.0) - sag;
            double f_low = f.applyAsDouble(a_low);
            double f_high = f.applyAsDouble(a_high);
            // expand upper bound if necessary
            int expand = 0;
            while (f_low * f_high > 0 && expand < 60) {
                a_high *= 2.0;
                f_high = f.applyAsDouble(a_high);
                expand++;
            }
            // If still same sign, fallback to approximate formula using parabola relation
            if (f_low * f_high > 0) {
                return (L*L)/(8.0*sag);
            }
            // bisection
            for (int iter = 0; iter < 100; iter++) {
                double mid = 0.5*(a_low + a_high);
                double fm = f.applyAsDouble(mid);
                if (Math.abs(fm) < 1e-12) return mid;
                if (f_low * fm <= 0) { a_high = mid; f_high = fm; } else { a_low = mid; f_low = fm; }
            }
            return 0.5*(a_low + a_high);
        }

        // Calculate precise catenary arc length given horizontal span L and sag (max deflection)
        public static double calculateCableLengthFromSagPrecise(double span, double sag) {
            if (sag <= 1e-12) return span;
            double a = solveAFromSag(span, sag);
            if (!Double.isFinite(a) || a <= 0) return span;
            return 2.0 * a * Math.sinh(span / (2.0 * a));
        }

        public static double[] interpolateGreatCircle(double lat1, double lon1, double lat2, double lon2, double fraction) {
            double rad = Math.PI/180.0; double phi1 = lat1 * rad, lambda1 = lon1 * rad; double phi2 = lat2 * rad, lambda2 = lon2 * rad; double x1 = Math.cos(phi1)*Math.cos(lambda1), y1 = Math.cos(phi1)*Math.sin(lambda1), z1 = Math.sin(phi1); double x2 = Math.cos(phi2)*Math.cos(lambda2), y2 = Math.cos(phi2)*Math.sin(lambda2), z2 = Math.sin(phi2); double dot = x1*x2 + y1*y2 + z1*z2; if (dot > 1.0) dot = 1.0; if (dot < -1.0) dot = -1.0; double omega = Math.acos(dot); if (Math.abs(omega) < 1e-12) return new double[]{lat1, lon1}; double sinOmega = Math.sin(omega); double t1 = Math.sin((1.0 - fraction) * omega) / sinOmega; double t2 = Math.sin(fraction * omega) / sinOmega; double x = t1*x1 + t2*x2, y = t1*y1 + t2*y2, z = t1*z1 + t2*z2; double phi = Math.atan2(z, Math.sqrt(x*x + y*y)); double lambda = Math.atan2(y, x); return new double[]{phi / rad, lambda / rad};
        }

        // New method: use a global ratio r so sag = r * span for every span.
        // Inputs:
        // - latlon: double[][] of points (start, towers..., end)
        // - totalCableLength: known total cable arc length along the whole route (meters)
        // - faultDistanceFromStart: measured arc length from start to fault (meters)
        // Returns a LocateResult with location and total horizontal length.
    public static LocateResult locateFaultToTowerUsingGlobalRatio(double[][] latlon, double totalCableLength, double faultDistanceFromStart) {
            if (latlon == null || latlon.length < 2) throw new IllegalArgumentException("latlon must have >=2 rows");
            if (totalCableLength <= 0) throw new IllegalArgumentException("totalCableLength must be > 0");
            if (faultDistanceFromStart < 0) throw new IllegalArgumentException("faultDistanceFromStart must be >= 0");

            int n = latlon.length;
            TowerCoord[] towers = new TowerCoord[n];
            for (int i = 0; i < n; i++) towers[i] = new TowerCoord(latlon[i][0], latlon[i][1]);
            int spanCount = n - 1;
            double[] spans = new double[spanCount];
            double totalHoriz = 0.0;
            for (int i = 0; i < spanCount; i++) { spans[i] = haversineDistanceMeters(towers[i].lat, towers[i].lon, towers[i+1].lat, towers[i+1].lon); totalHoriz += spans[i]; }

            // Find global ratio r so that sum over spans of arc_len(span, r*span) == totalCableLength
            java.util.function.DoubleUnaryOperator totalLenForR = (r) -> {
                if (r <= 0) r = 0.0;
                double s = 0.0;
                for (double sp : spans) { double sag = sp * r; s += (sag <= 1e-12) ? sp : calculateCableLengthFromSagPrecise(sp, sag); }
                return s;
            };

            double low = 1e-8, high = 0.5; // initial bounds for r
            double lowLen = totalLenForR.applyAsDouble(low);
            double highLen = totalLenForR.applyAsDouble(high);
            // expand high until highLen >= totalCableLength or until too many expands
            int expand = 0;
            while (highLen < totalCableLength && expand < 60) { high *= 2.0; highLen = totalLenForR.applyAsDouble(high); expand++; }

            double r = low;
            if (totalCableLength <= lowLen) r = low;
            else if (totalCableLength >= highLen) r = high;
            else {
                double tol = 1e-6;
                for (int iter = 0; iter < 100; iter++) {
                    double mid = 0.5 * (low + high);
                    double midLen = totalLenForR.applyAsDouble(mid);
                    if (Math.abs(midLen - totalCableLength) < tol) { r = mid; break; }
                    if (midLen < totalCableLength) low = mid; else high = mid;
                    r = mid;
                }
            }

            // compute per-span arc lengths with found r
            double[] arcLens = new double[spanCount];
            double sumArc = 0.0;
            for (int i = 0; i < spanCount; i++) { double sag = spans[i] * r; arcLens[i] = (sag <= 1e-12) ? spans[i] : calculateCableLengthFromSagPrecise(spans[i], sag); sumArc += arcLens[i]; }

            // locate by walking from start using faultDistanceFromStart (arc length from start)
            double remaining = faultDistanceFromStart;
        if (remaining <= 0) {
            FaultLocation fl = new FaultLocation(0, 0, 0.0, 0.0, true, towers[0].lat, towers[0].lon);
            return new LocateResult(fl, totalHoriz, sumArc, r);
            }
            for (int i = 0; i < spanCount; i++) {
                double len = arcLens[i];
                if (remaining <= len) {
                    double frac = (len == 0.0) ? 0.0 : (remaining / len);
                    if (frac < 0) frac = 0; if (frac > 1) frac = 1;
                    double offsetAlongSpan = frac * spans[i];
                    double[] latlonPos = interpolateGreatCircle(towers[i].lat, towers[i].lon, towers[i+1].lat, towers[i+1].lon, frac);
                    // assign to previous tower i (前一塔)
                    int assigned = i;
                    FaultLocation fl = new FaultLocation(i, assigned, offsetAlongSpan, remaining, false, latlonPos[0], latlonPos[1]);
                    return new LocateResult(fl, totalHoriz, sumArc, r);
                }
                remaining -= len;
            }

            // if we get here, faultDistanceFromStart >= total arc (assign to last tower)
            TowerCoord last = towers[n-1];
            FaultLocation fl = new FaultLocation(spanCount-1, n-1, spans[spanCount-1], Math.max(0.0, remaining), true, last.lat, last.lon);
            return new LocateResult(fl, totalHoriz, sumArc, r);
        }
        

    }

    public static void runExamples() {
        double[][] latlon = new double[][] { {31.229900, 121.472000}, {31.230416, 121.473701}, {31.231000, 121.480000}, {31.235000, 121.487000}, {31.240000, 121.495000}, {31.245000, 121.505000}, {31.248000, 121.510000}, {31.250000, 121.515000} };

        // 需要：totalCableLength（弧长）和 faultArcFromStart（弧长，从起点算起）
        // 为演示，使用基于 GPS 估算的总弧长作为示例并设置一个示例故障弧长
        int n = latlon.length;
        double totalCableLength = 6000.0; // 6 km
        double faultArcFromStart = 2300.0; // 示例：故障距起点的光缆长（m）

        System.out.println("线路 GPS 点（按顺序，包括起终点）：");
        for (int i = 0; i < n; i++) System.out.printf("%d: (%.6f, %.6f)\n", i, latlon[i][0], latlon[i][1]);
        System.out.println("========================================================>>>>");

        CableSagCalculator.LocateResult res3 = CableSagCalculator.locateFaultToTowerUsingGlobalRatio(latlon, totalCableLength, faultArcFromStart);
    System.out.printf("计算水平总长=%.2f m, 线缆总长=%.3f m, 全局悬链比例 r=%.6f\n", res3.totalHorizontalLength, res3.totalArcLength, res3.globalSagRatio);
        System.out.printf("故障距起点=%.3f m\n", faultArcFromStart);
        System.out.println(res3.location.toString());
    }

    public static void main(String[] args) { 
        runExamples(); 
    }

}
            
