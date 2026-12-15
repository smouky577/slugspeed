package com.drbaysinger.slugspeed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

/**
 * Проверява засичането с изкуствен запис, в който точното място на изстрела и удара е известно.
 * Изискване: грешка до 1 семпъл (0.02 ms при 48 kHz).
 */
public class AnalyzerTest {

    private static final int SR = 48000;

    private static Analyzer.Params params(double dist) {
        Analyzer.Params p = new Analyzer.Params();
        p.dist = dist;
        p.tempC = 20;
        p.phoneMuzzle = 0;
        p.phoneTarget = dist;
        return p;
    }

    /** Място на удара в семпли за дадена скорост на слъга. */
    private static int impactIndex(int shot, double v, Analyzer.Params p) {
        double t = p.dist / v + Analyzer.offset(p);
        return shot + (int) Math.round(t * SR);
    }

    /** Остър звук: започва от пълна амплитуда и затихва. */
    private static void addBang(short[] d, int at, double amp, double freq, double decayMs) {
        double tau = decayMs / 1000.0 * SR;
        for (int i = at; i < d.length; i++) {
            int k = i - at;
            double env = Math.exp(-k / tau);
            if (env < 1e-4) break;
            double v = d[i] + amp * env * Math.cos(2 * Math.PI * freq * k / SR);
            d[i] = (short) Math.max(-32768, Math.min(32767, Math.round(v)));
        }
    }

    private static short[] record(int len, int shot, int impact, double impactAmp, long seed) {
        short[] d = new short[len];
        Random r = new Random(seed);
        for (int i = 0; i < len; i++) d[i] = (short) Math.round(r.nextGaussian() * 30);   // слаб шум
        addBang(d, shot, 28000, 2500, 4);
        if (impact >= 0) addBang(d, impact, impactAmp, 4000, 3);
        return d;
    }

    @Test
    public void findsShotAndImpactWithinOneSample() {
        Analyzer.Params p = params(20);
        for (double v : new double[]{120, 200, 280, 380}) {
            int shot = 4800;
            int impact = impactIndex(shot, v, p);
            short[] d = record(SR, shot, impact, 12000, (long) v);
            // Тригерът е там, където звукът минава прага – малко след началото
            Analyzer.Result r = Analyzer.analyze(d, shot + 2, SR, p);
            assertTrue("found at v=" + v, r.found);
            assertEquals("shot at v=" + v, shot, r.shot, 1);
            assertEquals("impact at v=" + v, impact, r.impact, 1);
            assertEquals("speed at v=" + v, v, Analyzer.speed(r.shot, r.impact, SR, p), v * 0.005);
        }
    }

    @Test
    public void impactBeatsEarlierWeakEcho() {
        Analyzer.Params p = params(25);
        int shot = 4800;
        int impact = impactIndex(shot, 250, p);
        short[] d = record(SR, shot, impact, 12000, 7);
        addBang(d, impact - SR / 200, 1500, 1200, 2);   // слабо ехо 5 ms преди удара
        Analyzer.Result r = Analyzer.analyze(d, shot + 2, SR, p);
        assertTrue(r.found);
        assertEquals(impact, r.impact, 1);
    }

    @Test
    public void noImpactMeansNotFound() {
        Analyzer.Params p = params(20);
        short[] d = new short[SR];
        addBang(d, 4800, 28000, 2500, 4);     // само изстрел, без шум и без удар
        Analyzer.Result r = Analyzer.analyze(d, 4802, SR, p);
        assertFalse(r.found);
    }

    @Test
    public void windowCoversSpeedRange() {
        Analyzer.Params p = params(20);
        int shot = 4800;
        int[] w = Analyzer.window(shot, SR, SR, p);
        assertTrue(w[0] <= impactIndex(shot, p.vMax, p));
        assertTrue(w[1] >= impactIndex(shot, p.vMin, p));
        assertTrue(w[0] > shot);
    }

    @Test
    public void speedFormula() {
        Analyzer.Params p = params(20);
        double c = Analyzer.soundSpeed(20);
        assertEquals(343.2, c, 0.1);
        // dt = 20/250 + 20/c  →  v = 250
        int impact = (int) Math.round((20 / 250.0 + 20 / c) * SR);
        assertEquals(250, Analyzer.speed(0, impact, SR, p), 0.5);
        // Времето е по-кратко от закъснението на звука → невъзможно
        assertTrue(Double.isNaN(Analyzer.speed(0, 10, SR, p)));
    }
}
