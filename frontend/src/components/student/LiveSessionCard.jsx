import React from 'react';
import { Button } from '../common/Button';
import { StatusBadge } from '../common/StatusBadge';
import { SessionCountdownTimer } from '../common/SessionCountdownTimer';
import { Clock, User, Calendar, ArrowRight } from 'lucide-react';

export const LiveSessionCard = ({ session, onJoinSession }) => {
  const isLive = session.status === 'LIVE' || session.status === 'ACTIVE';

  return (
    <div className="p-5 rounded-2xl border border-[#303236] bg-[#17191B] hover:border-[#42464B] flex flex-col justify-between gap-4 transition-colors">
      <div className="space-y-3">
        <div className="flex items-start justify-between gap-2">
          <div className="min-w-0">
            <span className="font-mono text-[11px] font-semibold text-[#D4FF00] tracking-wider">
              {session.subjectCode}
            </span>
            <h4 className="font-display text-base font-semibold text-[#F5F5F5] mt-0.5 truncate">
              {session.subjectName}
            </h4>
          </div>
          <StatusBadge
            status={isLive ? 'LIVE' : session.status === 'SCHEDULED' ? 'PENDING' : 'CLOSED'}
          />
        </div>

        <div className="space-y-1.5 text-xs text-[#A1A1AA]">
          <div className="flex items-center gap-2">
            <User className="w-3.5 h-3.5 text-[#858B92] shrink-0" />
            <span className="truncate">{session.facultyName || 'Assigned Faculty'}</span>
          </div>
          <div className="flex items-center gap-2">
            <Calendar className="w-3.5 h-3.5 text-[#858B92] shrink-0" />
            <span className="tabular-nums">{session.date || 'Today'}</span>
          </div>
          <div className="flex items-center gap-2">
            <Clock className="w-3.5 h-3.5 text-[#858B92] shrink-0" />
            <span className="font-mono tabular-nums text-[#F5F5F5]">
              {session.startTime} – {session.endTime}
            </span>
          </div>
        </div>

        {isLive && (
          <div className="pt-1 flex justify-start">
            <SessionCountdownTimer
              endAt={session.endAt || session.qrExpiresAt}
              expiresAt={session.qrExpiresAt}
              endTime={session.endTime}
              sessionDate={session.date}
              status={session.status}
              size="sm"
            />
          </div>
        )}
      </div>

      <div className="pt-3 border-t border-[#25282B] flex items-center justify-between gap-2">
        <span className="text-[11px] font-medium text-[#858B92]">
          {session.alreadySubmitted
            ? `Recorded (${session.attendanceStatus || 'SUBMITTED'})`
            : isLive
            ? 'Ready to verify'
            : 'Standby'}
        </span>

        <Button
          variant={isLive && !session.alreadySubmitted ? 'primary' : 'outline'}
          size="sm"
          disabled={!isLive || !!session.alreadySubmitted}
          icon={<ArrowRight className="w-3.5 h-3.5" />}
          onClick={() => onJoinSession(session)}
        >
          {session.alreadySubmitted ? 'Submitted' : 'Join Session'}
        </Button>
      </div>
    </div>
  );
};
