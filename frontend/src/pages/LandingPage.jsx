import React from 'react';
import { Link } from 'react-router-dom';
import {
  QrCode,
  ScanFace,
  MapPin,
  Smartphone,
  ShieldAlert,
  ArrowRight,
  ChevronRight,
} from 'lucide-react';
import { SmartAttendanceLogo } from '../components/brand/SmartAttendanceLogo';
import { WireframeTerrain } from '../components/brand/WireframeTerrain';

export const LandingPage = () => {
  const pillars = [
    {
      index: '01',
      icon: QrCode,
      title: 'Session QR & Code',
      desc: 'Faculty broadcast time-bounded QR tokens and 6-digit manual codes tied strictly to an active class session.',
    },
    {
      index: '02',
      icon: ScanFace,
      title: 'Face Verification',
      desc: '512-dimensional ArcFace embeddings compare live front-camera captures against the enrolled student template.',
    },
    {
      index: '03',
      icon: MapPin,
      title: 'GPS Geofencing',
      desc: 'Browser geolocation checks whether the submission originates within the configured classroom attendance radius.',
    },
    {
      index: '04',
      icon: Smartphone,
      title: 'Device Binding',
      desc: 'Each student binds a primary browser fingerprint to flag unrecognized devices during attendance attempts.',
    },
    {
      index: '05',
      icon: ShieldAlert,
      title: 'Fraud Detection',
      desc: 'Rule-based checks (R1–R9) and an Isolation Forest anomaly model score every attempt before recording attendance.',
    },
  ];

  const steps = [
    { num: '1', role: 'Faculty', text: 'Creates a session for an assigned subject with GPS coordinates and duration.' },
    { num: '2', role: 'Student', text: 'Scans the live QR or enters the 6-digit code, then completes face, location, and device checks.' },
    { num: '3', role: 'Engine', text: 'Fraud rules and anomaly detection evaluate signals and persist the verified outcome.' },
    { num: '4', role: 'Admin & Faculty', text: 'Review live rosters, session closures, reports, and flagged proxy alerts in real time.' },
  ];

  return (
    <div className="min-h-screen bg-[#0B0D0E] text-[#F5F5F5] flex flex-col overflow-x-hidden">
      {/* Clean Aligned Navigation Header */}
      <header className="sticky top-0 z-40 h-16 bg-[#0B0D0E]/95 backdrop-blur-md border-b border-[#1F2225]">
        <div className="max-w-7xl mx-auto h-full px-4 sm:px-6 lg:px-8 flex items-center justify-between gap-4">
          <Link to="/" className="flex items-center gap-2.5 shrink-0 min-w-0">
            <SmartAttendanceLogo size={30} />
            <span className="font-display text-sm sm:text-[15px] font-bold tracking-tight text-[#F5F5F5] whitespace-nowrap">
              SMART ATTENDANCE
            </span>
          </Link>

          <nav aria-label="Landing navigation" className="hidden md:flex items-center gap-8 text-[13px] font-medium text-[#A1A1AA]">
            <a href="#features" className="hover:text-[#F5F5F5] transition-colors whitespace-nowrap">
              Verification Layers
            </a>
            <a href="#workflow" className="hover:text-[#F5F5F5] transition-colors whitespace-nowrap">
              How It Works
            </a>
          </nav>

          <Link
            to="/login"
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-[10px] bg-[#D4FF00] hover:bg-[#C1EB00] text-[#0B0D0E] text-[13px] font-semibold transition-colors min-h-[40px] shrink-0 whitespace-nowrap"
          >
            <span>Sign In</span>
            <ArrowRight className="w-3.5 h-3.5" />
          </Link>
        </div>
      </header>

      {/* Balanced Two-Column Hero with Abstract Electric-Lime Wireframe Waves (no human face) */}
      <section className="relative border-b border-[#1F2225]">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-14 sm:py-20 lg:py-24">
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-10 lg:gap-12 items-center">
            <div className="lg:col-span-6 space-y-6">
              <div className="inline-flex items-center gap-2 px-3 py-1 rounded-md bg-[#14171A] border border-[#272A2E] text-[11px] font-medium text-[#A1A1AA] tracking-wide uppercase">
                <span className="w-1.5 h-1.5 rounded-full bg-[#D4FF00]" />
                <span>Multi-Factor Classroom Verification</span>
              </div>

              <h1 className="font-display text-4xl sm:text-5xl lg:text-[56px] font-bold tracking-tight text-[#F5F5F5] leading-[1.06]">
                Attendance you can{' '}
                <span className="text-[#D4FF00]">verify.</span>
              </h1>

              <p className="text-[15px] sm:text-base text-[#A1A1AA] leading-relaxed max-w-xl">
                An attendance platform for colleges combining live session QR codes,
                biometric face recognition, GPS geofencing, device binding, and automated
                fraud detection across Student, Faculty, and Admin workspaces.
              </p>

              <div className="flex flex-col sm:flex-row sm:flex-wrap items-stretch sm:items-center gap-3 pt-1">
                <Link
                  to="/login"
                  className="inline-flex items-center justify-center gap-2 px-6 py-3 rounded-[10px] bg-[#D4FF00] hover:bg-[#C1EB00] text-[#0B0D0E] text-sm font-semibold transition-colors min-h-[44px] w-full sm:w-auto whitespace-nowrap"
                >
                  <span>Open Workspace</span>
                  <ArrowRight className="w-4 h-4" />
                </Link>
                <a
                  href="#features"
                  className="inline-flex items-center justify-center gap-1.5 px-5 py-3 rounded-[10px] bg-[#14171A] hover:bg-[#1D2024] border border-[#272A2E] text-[#F5F5F5] text-sm font-medium transition-colors min-h-[44px] w-full sm:w-auto whitespace-nowrap"
                >
                  <span>Explore Layers</span>
                  <ChevronRight className="w-4 h-4 text-[#9CA3AF]" />
                </a>
              </div>
            </div>

            {/* Frameless Abstract Mathematical Wireframe Waves blended naturally into dark canvas */}
            <div className="lg:col-span-6 relative">
              <div
                className="relative w-full aspect-[16/10] sm:aspect-[16/9] flex items-center justify-center overflow-hidden"
                style={{
                  maskImage:
                    'radial-gradient(ellipse 88% 82% at 54% 52%, black 52%, transparent 100%)',
                  WebkitMaskImage:
                    'radial-gradient(ellipse 88% 82% at 54% 52%, black 52%, transparent 100%)',
                }}
              >
                <WireframeTerrain
                  variant="hero"
                  opacity={0.74}
                  className="w-full h-full"
                />
              </div>
            </div>
          </div>
        </div>
      </section>

      {/* Verification Layers — 5 Consistent Stages */}
      <section id="features" className="max-w-7xl mx-auto w-full px-4 sm:px-6 lg:px-8 py-16 sm:py-20">
        <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 pb-8 border-b border-[#1F2225]">
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-[0.16em] text-[#D4FF00]">
              Security Pipeline
            </p>
            <h2 className="font-display text-2xl sm:text-3xl font-bold text-[#F5F5F5] mt-1 tracking-tight">
              Five checks before marking present
            </h2>
          </div>
          <p className="text-xs sm:text-[13px] text-[#858B92] max-w-sm">
            Every attendance attempt runs sequentially through server-verified checks.
          </p>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-px bg-[#232629] border border-[#232629] rounded-2xl overflow-hidden mt-8">
          {pillars.map((item) => {
            const Icon = item.icon;
            return (
              <div
                key={item.index}
                className="bg-[#111315] p-6 flex flex-col gap-4 hover:bg-[#16191C] transition-colors h-full"
              >
                <div className="flex items-center justify-between">
                  <div className="w-9 h-9 rounded-lg bg-[#191F09] border border-[#D4FF00]/20 text-[#D4FF00] flex items-center justify-center shrink-0">
                    <Icon className="w-4 h-4" />
                  </div>
                  <span className="font-mono text-[11px] text-[#94A3B8] tabular-nums">
                    {item.index}
                  </span>
                </div>
                <div className="flex-1">
                  <h3 className="font-display text-[15px] font-semibold text-[#F5F5F5]">
                    {item.title}
                  </h3>
                  <p className="text-xs text-[#9CA3AF] leading-relaxed mt-1.5">
                    {item.desc}
                  </p>
                </div>
              </div>
            );
          })}
        </div>
      </section>

      {/* Workflow */}
      <section id="workflow" className="border-t border-[#1F2225] bg-[#090B0C]">
        <div className="max-w-7xl mx-auto w-full px-4 sm:px-6 lg:px-8 py-16 sm:py-20">
          <div className="mb-10">
            <p className="text-[11px] font-semibold uppercase tracking-[0.16em] text-[#D4FF00]">
              How It Works
            </p>
            <h2 className="font-display text-2xl sm:text-3xl font-bold text-[#F5F5F5] mt-1 tracking-tight">
              From live session to verified roster
            </h2>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-6">
            {steps.map((s) => (
              <div key={s.num} className="border-t border-[#272A2E] pt-5 space-y-2">
                <div className="flex items-center justify-between">
                  <span className="font-display text-2xl font-bold text-[#D4FF00] tabular-nums">
                    0{s.num}
                  </span>
                  <span className="text-[11px] font-medium uppercase tracking-wider text-[#6E737B]">
                    {s.role}
                  </span>
                </div>
                <p className="text-[13px] text-[#9CA3AF] leading-relaxed">
                  {s.text}
                </p>
              </div>
            ))}
          </div>
        </div>
      </section>

      {/* Footer */}
      <footer className="mt-auto border-t border-[#1F2225] bg-[#0B0D0E]">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-6 flex flex-col sm:flex-row items-center justify-between gap-4 text-xs text-[#6E737B]">
          <div className="flex items-center gap-2">
            <SmartAttendanceLogo size={20} />
            <span className="font-display font-semibold text-[#F5F5F5]">Smart Attendance</span>
            <span>· Fraud Detection Platform</span>
          </div>
          <Link to="/login" className="text-[#A1A1AA] hover:text-[#D4FF00] transition-colors">
            Sign in to continue
          </Link>
        </div>
      </footer>
    </div>
  );
};
