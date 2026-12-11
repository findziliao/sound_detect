package com.arrano.sounddetect;

final class AWeighting {
    private final Section[] sections;
    private final double gain;

    AWeighting(int sampleRate) {
        double low = pole(20.598997, sampleRate);
        double midLow = pole(107.65265, sampleRate);
        double midHigh = pole(737.86223, sampleRate);
        double high = pole(12194.217, sampleRate);
        // Bilinear transform of the analog A-weighting filter.
        sections = new Section[]{
                new Section(low, low, 1),
                new Section(midLow, midHigh, 1),
                new Section(high, high, -1)
        };
        double reference = 2 * Math.PI * 1000 / sampleRate;
        double magnitude = 1;
        for (Section section : sections) magnitude *= section.magnitude(reference);
        gain = 1 / magnitude;
    }

    private static double pole(double frequency, int sampleRate) {
        double ratio = Math.PI * frequency / sampleRate;
        return (1 - ratio) / (1 + ratio);
    }

    double apply(double sample) {
        for (Section section : sections) sample = section.apply(sample);
        return sample * gain;
    }

    private static final class Section {
        private final double pole1;
        private final double pole2;
        private final int zero;
        private double delay1;
        private double delay2;

        Section(double pole1, double pole2, int zero) {
            this.pole1 = pole1;
            this.pole2 = pole2;
            this.zero = zero;
        }

        double apply(double input) {
            double output = input + delay1;
            delay1 = -2 * zero * input + (pole1 + pole2) * output + delay2;
            delay2 = input - pole1 * pole2 * output;
            return output;
        }

        double magnitude(double radians) {
            double cosine = Math.cos(radians);
            return distance(zero, cosine) * distance(zero, cosine)
                    / (distance(pole1, cosine) * distance(pole2, cosine));
        }

        private static double distance(double root, double cosine) {
            return Math.sqrt(1 + root * root - 2 * root * cosine);
        }
    }
}
