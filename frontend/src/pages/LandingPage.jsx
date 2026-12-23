import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  ShieldCheck,
  QrCode,
  ScanFace,
  MapPin,
  Smartphone,
  ShieldAlert,
  Lock,
  ArrowRight,
  CheckCircle2,
  Menu,
  X,
  Users,
  Cpu,
  UserCheck,
  DatabaseZap,
  Layers,
} from 'lucide-react';
import { Button } from '../components/common/Button';

const FEATURES = [
  {
    title: 'AI Face Recognition',
    description:
      'ArcFace-based facial verification for accurate face matching and identity verification during attendance.',
    icon: ScanFace,
    accent: 'bg-blue-500/10 text-blue-400 border-blue-500/20',
  },
  {
    title: 'GPS Location Verification',
    description:
      'Verify attendance within the authorized location using real-time GPS accuracy and geofence validation.',
    icon: MapPin,
    accent: 'bg-emerald-500/10 text-emerald-400 border-emerald-500/20',
  },
  {
    title: 'Device Fingerprinting',
    description:
      'Recognize registered student devices and identify suspicious device changes before attendance is accepted.',
    icon: Smartphone,
    accent: 'bg-indigo-500/10 text-indigo-400 border-indigo-500/20',
  },
  {
    title: 'QR Code Attendance',
    description:
      'Dynamic QR-based attendance sessions with short-lived, time-bound verification to stop code sharing.',
    icon: QrCode,
    accent: 'bg-cyan-500/10 text-cyan-400 border-cyan-500/20',
  },
  {
    title: 'AI Fraud Detection',
    description:
      'Combines deterministic rule-based fraud checks with IsolationForest anomaly detection for risk scoring.',
    icon: ShieldAlert,
    accent: 'bg-rose-500/10 text-rose-400 border-rose-500/20',
  },
  {
    title: 'Role-Based Access Control',
    description:
      'Separate Admin, Faculty, and Student dashboards with strict server-side authorization based on verified roles.',
    icon: Lock,
    accent: 'bg-amber-500/10 text-amber-400 border-amber-500/20',
  },
];

const WORKFLOW_STEPS = [
  {
    step: '01',
    title: 'Create Attendance Session',
    description: 'Faculty creates an attendance session with subject, timing, and authorized location.',
    icon: Users,
  },
  {
    step: '02',
    title: 'Scan Dynamic QR Code',
    description: 'Student scans the dynamic, time-bound QR code issued for the active session.',
    icon: QrCode,
  },
  {
    step: '03',
    title: 'Face Verification',
    description: 'Face verification checks live biometric similarity against the enrolled student template.',
    icon: ScanFace,
  },
  {
    step: '04',
    title: 'GPS Verification',
    description: 'GPS verification validates coordinate freshness, accuracy, and authorized campus radius.',
    icon: MapPin,
  },
  {
    step: '05',
    title: 'Device Verification',
    description: 'Device verification confirms the check-in originates from the registered student device.',
    icon: Smartphone,
  },
  {
    step: '06',
    title: 'Fraud Detection',
    description: 'Rule-based checks and IsolationForest ML scoring evaluate signals for suspicious activity.',
    icon: ShieldAlert,
  },
  {
    step: '07',
    title: 'Record Attendance',
    description: 'Attendance is persisted in the database only when mandatory verification succeeds.',
    icon: DatabaseZap,
  },
];

const HERO_PIPELINE_SIGNALS = [
  { label: 'Dynamic Session QR', detail: 'Time-bound cryptographic token check', icon: QrCode, badge: 'STAGE 01' },
  { label: 'ArcFace Face Match', detail: '512D biometric similarity verification', icon: ScanFace, badge: 'STAGE 02' },
  { label: 'GPS Geofence Check', detail: 'Authoritative coordinate & accuracy validation', icon: MapPin, badge: 'STAGE 03' },
  { label: 'Device Fingerprint', detail: 'Bound hardware signature check', icon: Smartphone, badge: 'STAGE 04' },
  { label: 'AI Fraud Engine', detail: 'Rules + IsolationForest anomaly evaluation', icon: ShieldAlert, badge: 'STAGE 05' },
];

export const LandingPage = () => {
  const navigate = useNavigate();
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  const handleLoginClick = () => {
    setMobileMenuOpen(false);
    navigate('/login');
  };

  const scrollToSection = (sectionId) => {
    setMobileMenuOpen(false);
    const el = document.getElementById(sectionId);
    if (el) {
      el.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
  };

  return (
    <div id="home" className="min-h-screen bg-slate-950 text-slate-100 flex flex-col font-sans selection:bg-blue-600 selection:text-white relative overflow-x-clip">
      {/* Subtle Ambient Background */}
      <div className="absolute inset-0 bg-[radial-gradient(circle_at_top,_var(--tw-gradient-stops))] from-blue-950/35 via-slate-950 to-slate-950 pointer-events-none" />
      <div className="absolute -top-24 left-1/2 -translate-x-1/2 w-[820px] h-[420px] bg-blue-600/10 rounded-full blur-3xl pointer-events-none" />

      {/* A. NAVIGATION BAR */}
      <header className="sticky top-0 z-50 bg-slate-950/90 backdrop-blur-md border-b border-slate-800/80">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-18 sm:h-20 flex items-center justify-between gap-4">
          <a
            href="#home"
            onClick={(e) => {
              e.preventDefault();
              scrollToSection('home');
            }}
            className="flex items-center space-x-3 focus:outline-none group"
          >
            <div className="p-2.5 rounded-xl bg-blue-600 text-white shadow-lg shadow-blue-600/25 ring-1 ring-white/15 group-hover:bg-blue-500 transition-colors">
              <ShieldCheck className="w-6 h-6" />
            </div>
            <div>
              <span className="text-base sm:text-lg font-bold tracking-tight text-white block leading-snug">
                Smart Attendance
              </span>
              <span className="text-[11px] text-slate-400 font-medium hidden sm:block">
                Fraud Detection Platform
              </span>
            </div>
          </a>

          {/* Desktop Navigation */}
          <nav aria-label="Primary Navigation" className="hidden md:flex items-center space-x-8 text-sm font-medium text-slate-300">
            <a
              href="#home"
              onClick={(e) => {
                e.preventDefault();
                scrollToSection('home');
              }}
              className="hover:text-white transition-colors"
            >
              Home
            </a>
            <a
              href="#features"
              onClick={(e) => {
                e.preventDefault();
                scrollToSection('features');
              }}
              className="hover:text-white transition-colors"
            >
              Features
            </a>
            <a
              href="#how-it-works"
              onClick={(e) => {
                e.preventDefault();
                scrollToSection('how-it-works');
              }}
              className="hover:text-white transition-colors"
            >
              How It Works
            </a>
            <a
              href="#about"
              onClick={(e) => {
                e.preventDefault();
                scrollToSection('about');
              }}
              className="hover:text-white transition-colors"
            >
              About
            </a>
          </nav>

          {/* Desktop Login + Mobile Menu Toggle */}
          <div className="flex items-center space-x-3">
            <Button
              variant="primary"
              size="md"
              onClick={handleLoginClick}
              icon={<ArrowRight className="w-4 h-4" />}
              className="font-semibold shadow-md shadow-blue-600/20"
            >
              Login
            </Button>

            <button
              type="button"
              onClick={() => setMobileMenuOpen((prev) => !prev)}
              aria-label={mobileMenuOpen ? 'Close navigation menu' : 'Open navigation menu'}
              aria-expanded={mobileMenuOpen}
              className="md:hidden p-2 rounded-lg border border-slate-800 bg-slate-900 text-slate-300 hover:text-white hover:bg-slate-800 transition-colors"
            >
              {mobileMenuOpen ? <X className="w-5 h-5" /> : <Menu className="w-5 h-5" />}
            </button>
          </div>
        </div>

        {/* Mobile Navigation Drawer */}
        {mobileMenuOpen && (
          <nav
            aria-label="Mobile Navigation"
            className="md:hidden border-t border-slate-800 bg-slate-950/95 px-4 py-4 space-y-2 text-sm font-medium text-slate-300"
          >
            <a
              href="#home"
              onClick={(e) => {
                e.preventDefault();
                scrollToSection('home');
              }}
              className="block px-3 py-2 rounded-lg hover:bg-slate-900 hover:text-white transition-colors"
            >
              Home
            </a>
            <a
              href="#features"
              onClick={(e) => {
                e.preventDefault();
                scrollToSection('features');
              }}
              className="block px-3 py-2 rounded-lg hover:bg-slate-900 hover:text-white transition-colors"
            >
              Features
            </a>
            <a
              href="#how-it-works"
              onClick={(e) => {
                e.preventDefault();
                scrollToSection('how-it-works');
              }}
              className="block px-3 py-2 rounded-lg hover:bg-slate-900 hover:text-white transition-colors"
            >
              How It Works
            </a>
            <a
              href="#about"
              onClick={(e) => {
                e.preventDefault();
                scrollToSection('about');
              }}
              className="block px-3 py-2 rounded-lg hover:bg-slate-900 hover:text-white transition-colors"
            >
              About
            </a>
          </nav>
        )}
      </header>

      <main className="flex-1 relative z-10">
        {/* B. HERO SECTION */}
        <section className="py-16 sm:py-24 lg:py-28 px-4 sm:px-6 lg:px-8 max-w-7xl mx-auto">
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-12 lg:gap-10 items-center">
            <div className="lg:col-span-7 space-y-6 text-center lg:text-left">
              <div className="inline-flex items-center space-x-2 px-3.5 py-1.5 rounded-full bg-blue-950/80 border border-blue-800/60 text-blue-300 text-xs font-medium">
                <Cpu className="w-3.5 h-3.5 text-blue-400" />
                <span>Multi-Signal Verification & Fraud Prevention</span>
              </div>

              <h1 className="text-3xl sm:text-5xl lg:text-[3.25rem] font-extrabold tracking-tight text-white leading-[1.15]">
                Smart Attendance Fraud Detection System
              </h1>

              <p className="text-base sm:text-lg text-slate-300 max-w-2xl mx-auto lg:mx-0 leading-relaxed">
                An intelligent attendance management platform that combines facial recognition, GPS location verification, device fingerprinting and AI-powered fraud detection to provide secure and reliable attendance tracking.
              </p>

              <div className="pt-2 flex flex-col sm:flex-row items-center justify-center lg:justify-start gap-3.5">
                <Button
                  variant="primary"
                  size="lg"
                  onClick={handleLoginClick}
                  icon={<ArrowRight className="w-5 h-5" />}
                  className="w-full sm:w-auto px-7 py-3 font-semibold text-base shadow-xl shadow-blue-600/25"
                >
                  Get Started
                </Button>
                <Button
                  variant="outline"
                  size="lg"
                  onClick={() => scrollToSection('features')}
                  className="w-full sm:w-auto px-7 py-3 font-semibold text-base bg-slate-900/80 border-slate-700 text-slate-200 hover:bg-slate-800 hover:text-white"
                >
                  Explore Features
                </Button>
              </div>
            </div>

            {/* Hero Illustration Card */}
            <div className="lg:col-span-5">
              <div className="bg-slate-900/90 border border-slate-800 rounded-3xl p-6 shadow-2xl space-y-4">
                <div className="flex items-center justify-between pb-3 border-b border-slate-800">
                  <div className="flex items-center space-x-2.5">
                    <div className="p-2 rounded-xl bg-blue-600/15 text-blue-400 border border-blue-500/25">
                      <ShieldCheck className="w-5 h-5" />
                    </div>
                    <div>
                      <p className="text-sm font-semibold text-white">Verification Pipeline</p>
                      <p className="text-[11px] text-slate-400">Multi-layer anti-proxy enforcement</p>
                    </div>
                  </div>
                  <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-[10px] font-semibold uppercase tracking-wider bg-emerald-500/10 text-emerald-400 border border-emerald-500/20">
                    <span className="w-1.5 h-1.5 rounded-full bg-emerald-400" />
                    Server Verified
                  </span>
                </div>

                <div className="space-y-2.5">
                  {HERO_PIPELINE_SIGNALS.map((signal) => {
                    const Icon = signal.icon;
                    return (
                      <div
                        key={signal.badge}
                        className="flex items-center justify-between gap-3 p-3 rounded-2xl bg-slate-950/70 border border-slate-800/80"
                      >
                        <div className="flex items-center space-x-3 min-w-0">
                          <div className="p-2 rounded-xl bg-slate-900 border border-slate-800 text-blue-400 shrink-0">
                            <Icon className="w-4 h-4" />
                          </div>
                          <div className="min-w-0">
                            <p className="text-xs font-semibold text-white truncate">{signal.label}</p>
                            <p className="text-[11px] text-slate-400 truncate">{signal.detail}</p>
                          </div>
                        </div>
                        <span className="text-[10px] font-mono font-semibold text-slate-400 bg-slate-900 border border-slate-800 px-2 py-1 rounded-lg shrink-0">
                          {signal.badge}
                        </span>
                      </div>
                    );
                  })}
                </div>

                <div className="pt-2 flex items-center justify-between text-xs text-slate-400 border-t border-slate-800/80">
                  <span className="flex items-center gap-1.5">
                    <UserCheck className="w-4 h-4 text-emerald-400" />
                    <span>Zero-trust backend signal aggregation</span>
                  </span>
                  <span className="text-[11px] font-semibold text-blue-400">RBAC Protected</span>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* C. FEATURES SECTION */}
        <section id="features" className="scroll-mt-20 py-16 sm:py-24 bg-slate-900/50 border-y border-slate-800/80">
          <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
            <div className="text-center max-w-2xl mx-auto space-y-3">
              <p className="text-xs font-semibold uppercase tracking-wider text-blue-400">
                Core Capabilities
              </p>
              <h2 className="text-3xl sm:text-4xl font-bold tracking-tight text-white">
                Built for Secure & Reliable Attendance
              </h2>
              <p className="text-sm text-slate-400">
                Six integrated security and intelligence modules safeguard every attendance check-in.
              </p>
            </div>

            <div className="mt-14 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-6">
              {FEATURES.map((feature) => {
                const Icon = feature.icon;
                return (
                  <div
                    key={feature.title}
                    className="bg-slate-900/90 border border-slate-800 rounded-2xl p-6 space-y-4 hover:border-slate-700 transition-colors"
                  >
                    <div className={`p-3 rounded-xl border w-fit ${feature.accent}`}>
                      <Icon className="w-6 h-6" />
                    </div>
                    <div className="space-y-2">
                      <h3 className="text-base font-semibold text-white">{feature.title}</h3>
                      <p className="text-xs sm:text-sm text-slate-400 leading-relaxed">
                        {feature.description}
                      </p>
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        </section>

        {/* D. HOW IT WORKS SECTION */}
        <section id="how-it-works" className="scroll-mt-20 py-16 sm:py-24 max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
          <div className="text-center max-w-2xl mx-auto space-y-3">
            <p className="text-xs font-semibold uppercase tracking-wider text-blue-400">
              How It Works
            </p>
            <h2 className="text-3xl sm:text-4xl font-bold tracking-tight text-white">
              7-Step Verified Attendance Workflow
            </h2>
            <p className="text-sm text-slate-400">
              Every attendance submission passes through mandatory verification and fraud evaluation stages before persistence.
            </p>
          </div>

          <div className="mt-14 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-5">
            {WORKFLOW_STEPS.map((item) => {
              const Icon = item.icon;
              return (
                <div
                  key={item.step}
                  className="bg-slate-900/90 border border-slate-800 rounded-2xl p-6 space-y-4 hover:border-blue-500/40 transition-colors flex flex-col justify-between"
                >
                  <div className="space-y-4">
                    <div className="flex items-center justify-between">
                      <span className="inline-flex items-center justify-center w-9 h-9 rounded-xl bg-blue-600/15 text-blue-400 border border-blue-500/30 font-bold text-xs font-mono">
                        {item.step}
                      </span>
                      <Icon className="w-5 h-5 text-slate-400" />
                    </div>
                    <div className="space-y-1.5">
                      <h3 className="text-base font-semibold text-white">{item.title}</h3>
                      <p className="text-xs text-slate-400 leading-relaxed">{item.description}</p>
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        </section>

        {/* E. ABOUT SECTION */}
        <section id="about" className="scroll-mt-20 py-16 sm:py-24 bg-slate-900/50 border-t border-slate-800/80 px-4 sm:px-6 lg:px-8">
          <div className="max-w-7xl mx-auto">
            <div className="bg-slate-900/90 border border-slate-800 rounded-3xl p-8 sm:p-12 shadow-2xl grid grid-cols-1 lg:grid-cols-12 gap-8 items-center">
              <div className="lg:col-span-7 space-y-4">
                <div className="inline-flex items-center space-x-2 px-3 py-1 rounded-full bg-slate-800 text-slate-300 text-xs font-medium">
                  <Layers className="w-3.5 h-3.5 text-blue-400" />
                  <span>About Smart Attendance</span>
                </div>
                <h2 className="text-2xl sm:text-3xl font-bold tracking-tight text-white">
                  Eliminating Proxy Attendance with Multi-Layer Verification
                </h2>
                <p className="text-sm text-slate-300 leading-relaxed">
                  Smart Attendance Fraud Detection System is designed to reduce proxy attendance and strengthen academic attendance management through layered verification and intelligent fraud analysis. Instead of relying on a single static check-in, the platform correlates session QR validity, biometric facial recognition, authorized campus geolocation, registered device fingerprints, and AI anomaly scoring.
                </p>
                <p className="text-xs sm:text-sm text-slate-400 leading-relaxed">
                  Every user signs in with server-verified institutional credentials and receives access strictly scoped to their Admin, Faculty, or Student role.
                </p>
              </div>

              <div className="lg:col-span-5 grid grid-cols-1 gap-3 text-xs text-slate-300">
                <div className="flex items-start space-x-3 p-4 rounded-2xl bg-slate-950/70 border border-slate-800">
                  <CheckCircle2 className="w-4 h-4 text-blue-400 shrink-0 mt-0.5" />
                  <span>Server-authoritative signal validation prevents client-side status tampering</span>
                </div>
                <div className="flex items-start space-x-3 p-4 rounded-2xl bg-slate-950/70 border border-slate-800">
                  <CheckCircle2 className="w-4 h-4 text-blue-400 shrink-0 mt-0.5" />
                  <span>BCrypt password security and stateless JWT role authorization across services</span>
                </div>
                <div className="flex items-start space-x-3 p-4 rounded-2xl bg-slate-950/70 border border-slate-800">
                  <CheckCircle2 className="w-4 h-4 text-blue-400 shrink-0 mt-0.5" />
                  <span>Privacy-preserving biometric embeddings and hashed device identifiers</span>
                </div>
              </div>
            </div>
          </div>
        </section>
      </main>

      {/* F. FOOTER */}
      <footer className="bg-slate-950 border-t border-slate-800/80 py-10 px-4 sm:px-6 lg:px-8">
        <div className="max-w-7xl mx-auto flex flex-col md:flex-row items-center justify-between gap-6">
          <div className="flex items-center space-x-3">
            <div className="p-2 rounded-lg bg-blue-600 text-white">
              <ShieldCheck className="w-5 h-5" />
            </div>
            <div>
              <span className="text-sm font-bold text-white block">
                Smart Attendance Fraud Detection System
              </span>
              <span className="text-xs text-slate-400 block">
                Secure, multi-signal attendance verification and fraud prevention.
              </span>
            </div>
          </div>

          <div className="flex items-center space-x-6 text-xs font-medium text-slate-400">
            <a
              href="#about"
              onClick={(e) => {
                e.preventDefault();
                scrollToSection('about');
              }}
              className="hover:text-white transition-colors"
            >
              About
            </a>
            <a
              href="#features"
              onClick={(e) => {
                e.preventDefault();
                scrollToSection('features');
              }}
              className="hover:text-white transition-colors"
            >
              Features
            </a>
            <button
              type="button"
              onClick={handleLoginClick}
              className="text-blue-400 hover:text-blue-300 font-semibold transition-colors"
            >
              Login
            </button>
          </div>

          <p className="text-xs text-slate-500 text-center md:text-right">
            &copy; 2026 Smart Attendance Fraud Detection System. All rights reserved.
          </p>
        </div>
      </footer>
    </div>
  );
};
