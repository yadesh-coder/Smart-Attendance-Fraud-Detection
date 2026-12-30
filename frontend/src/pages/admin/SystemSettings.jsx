import React, { useState, useEffect } from 'react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { CloudDemoBanner, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { FormInput } from '../../components/forms/FormInput';
import { LoadingSpinner } from '../../components/common/LoadingSpinner';
import { useToast } from '../../context/ToastContext';
import { adminService } from '../../services/adminService';
import { Save, Bell, Shield, Sliders, UserCog } from 'lucide-react';

export const SystemSettings = () => {
  const { addToast } = useToast();
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);

  const [settings, setSettings] = useState({
    geoFencingRadiusMeters: 50,
    faceRecognitionThreshold: 0.82,
    qrCodeValiditySeconds: 60,
    effectiveQrRotationSeconds: 60,
    storedQrCodeValiditySeconds: null,
    requireDeviceVerification: true,
    allowProxyAppeal: true,
    notifyOnCriticalFraud: true,
    version: 0,
  });

  const [sessionTimeoutMinutes, setSessionTimeoutMinutes] = useState('30');
  const [emailNotifications, setEmailNotifications] = useState(true);
  const [saveError, setSaveError] = useState(null);

  const loadSettings = async () => {
    setLoading(true);
    setSaveError(null);
    try {
      const data = await adminService.getSystemSettings();
      if (data) {
        setSettings({
          geoFencingRadiusMeters: data.geoFencingRadiusMeters ?? 50,
          faceRecognitionThreshold: data.faceRecognitionThreshold ?? 0.82,
          qrCodeValiditySeconds: data.effectiveQrRotationSeconds ?? data.qrCodeValiditySeconds ?? 60,
          effectiveQrRotationSeconds: data.effectiveQrRotationSeconds ?? 60,
          storedQrCodeValiditySeconds: data.storedQrCodeValiditySeconds ?? null,
          requireDeviceVerification: data.requireDeviceVerification ?? true,
          allowProxyAppeal: data.allowProxyAppeal ?? true,
          notifyOnCriticalFraud: data.notifyOnCriticalFraud ?? true,
          version: data.version ?? 0,
        });
      }
    } catch (err) {
      setSaveError(err?.message || 'Could not retrieve system settings from backend.');
      addToast('error', 'Load Failed', err?.message || 'Could not retrieve application preferences.');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadSettings();
  }, []);

  const handleSave = async (e) => {
    e.preventDefault();
    setSaving(true);
    setSaveError(null);
    try {
      // Persist only implemented mutable settings; unsupported preferences stay read-only and excluded.
      const updated = await adminService.updateSystemSettings({
        geoFencingRadiusMeters: settings.geoFencingRadiusMeters,
        faceRecognitionThreshold: settings.faceRecognitionThreshold,
        qrCodeValiditySeconds: settings.effectiveQrRotationSeconds ?? 60,
      });
      if (updated) {
        setSettings({
          geoFencingRadiusMeters: updated.geoFencingRadiusMeters,
          faceRecognitionThreshold: updated.faceRecognitionThreshold,
          qrCodeValiditySeconds: updated.effectiveQrRotationSeconds ?? updated.qrCodeValiditySeconds ?? 60,
          effectiveQrRotationSeconds: updated.effectiveQrRotationSeconds ?? 60,
          storedQrCodeValiditySeconds: updated.storedQrCodeValiditySeconds ?? null,
          requireDeviceVerification: updated.requireDeviceVerification,
          allowProxyAppeal: updated.allowProxyAppeal,
          notifyOnCriticalFraud: updated.notifyOnCriticalFraud,
          version: updated.version ?? 0,
        });
      }
      addToast('success', 'Settings Saved', 'Active runtime settings saved and persisted successfully.');
    } catch (err) {
      const msg = err?.data?.message || err?.response?.data?.message || err?.message || 'Failed to update settings.';
      setSaveError(msg);
      addToast('error', 'Save Error', msg);
    } finally {
      setSaving(false);
    }
  };

  if (loading) {
    return (
      <div className="py-12">
        <LoadingSpinner label="Loading Application Preferences..." size="lg" />
      </div>
    );
  }

  return (
    <div className="space-y-6 max-w-3xl">
      <PageHeader
        title="Admin System Settings"
        subtitle="Manage persistent administrative policy preferences and security configuration values."
      />

      {saveError && (
        <div className="p-3.5 rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs">
          {saveError}
        </div>
      )}

      <div className="p-3.5 rounded-xl bg-amber-50 dark:bg-amber-950/40 border border-amber-200 dark:border-amber-800/70 text-amber-800 dark:text-amber-300 text-xs">
        <strong>Enforcement Status:</strong> Default geofence radius applies to new sessions when faculty omit a custom radius (existing sessions keep their saved radius). Minimum facial match score ratio (0.50–0.99) is read live from the database on every face verification without restart. Dynamic QR rotation is fixed at 60 seconds and device verification remains mandatory. Session timeout, email notifications, and proxy appeal workflows are not yet implemented.
      </div>

      <form onSubmit={handleSave} className="space-y-6">
        {/* Account Settings */}
        <Card
          title="Account Settings"
          subtitle="Administrative account preferences (not yet supported)"
        >
          <div className="space-y-4">
            <FormInput
              label="Admin Inactivity Session Timeout (minutes — Unavailable)"
              type="number"
              value={sessionTimeoutMinutes}
              disabled
              onChange={(e) => setSessionTimeoutMinutes(e.target.value)}
              helperText="Not implemented. JWT expiry is enforced server-side."
            />
          </div>
        </Card>

        {/* Security Settings */}
        <Card
          title="Security Settings"
          subtitle="Anti-proxy verification policies and parameter rules"
        >
          <div className="space-y-4">
            <FormInput
              label="Default Geofence Radius for New Sessions (Meters — Active Default)"
              type="number"
              value={settings.geoFencingRadiusMeters}
              onChange={(e) =>
                setSettings({ ...settings, geoFencingRadiusMeters: Number(e.target.value) })
              }
              helperText="Used as default for new sessions when no explicit faculty radius is supplied (cached 30s; fallback 100m if unavailable). Stored default 50m is stricter than legacy 100m fallback."
            />

            <FormInput
              label="Dynamic QR Refresh Interval (Seconds — Authoritative 60s)"
              type="number"
              value={settings.effectiveQrRotationSeconds ?? settings.qrCodeValiditySeconds ?? 60}
              disabled
              readOnly
              helperText={
                settings.storedQrCodeValiditySeconds != null &&
                settings.storedQrCodeValiditySeconds !== (settings.effectiveQrRotationSeconds ?? 60)
                  ? `Authoritative backend rotation interval enforced for all live sessions (60s). Stored database preference is currently ${settings.storedQrCodeValiditySeconds}s pending synchronization.`
                  : 'Authoritative backend rotation interval enforced for all live sessions (60s). Manual attendance codes remain valid until session close.'
              }
            />

            <FormInput
              label="Minimum Facial Match Score Ratio (0.50 to 0.99 — Live Runtime Policy)"
              type="number"
              step="0.01"
              min="0.50"
              max="0.99"
              value={settings.faceRecognitionThreshold}
              onChange={(e) =>
                setSettings({ ...settings, faceRecognitionThreshold: Number(e.target.value) })
              }
              helperText="Enforced live by cloud-api on every face verification without restart (validated range: 0.50–0.99; fallback 0.82 only if database row is unavailable)."
            />

            <div className="flex items-center justify-between p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 text-xs">
              <div>
                <p className="font-semibold text-slate-800 dark:text-slate-200">
                  Require Hardware Device Verification <span className="ml-1 text-[10px] font-bold text-emerald-600 dark:text-emerald-400">(MANDATORY)</span>
                </p>
                <p className="text-slate-500 text-[11px]">Mandatory for all attendance submissions. Cannot be disabled without explicit policy approval.</p>
              </div>
              <input
                type="checkbox"
                checked={true}
                disabled
                readOnly
                className="w-4 h-4 text-[#D4FF00] rounded border-slate-300 opacity-70 cursor-not-allowed"
              />
            </div>
          </div>
        </Card>

        {/* Notification Preferences */}
        <Card
          title="Notification Preferences"
          subtitle="External notification dispatch is not yet implemented"
        >
          <div className="space-y-3 text-xs">
            <div className="flex items-center justify-between p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 opacity-70">
              <div>
                <p className="font-semibold text-slate-800 dark:text-slate-200">
                  Critical Fraud Alert Emails <span className="ml-1 text-[10px] font-semibold text-slate-500">(UNSUPPORTED)</span>
                </p>
                <p className="text-slate-500 text-[11px]">No external email/notification dispatcher is configured.</p>
              </div>
              <input
                type="checkbox"
                checked={settings.notifyOnCriticalFraud}
                disabled
                readOnly
                className="w-4 h-4 text-[#D4FF00] rounded border-slate-300 cursor-not-allowed"
              />
            </div>

            <div className="flex items-center justify-between p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 opacity-70">
              <div>
                <p className="font-semibold text-slate-800 dark:text-slate-200">
                  System Digest Emails <span className="ml-1 text-[10px] font-semibold text-slate-500">(UNSUPPORTED)</span>
                </p>
                <p className="text-slate-500 text-[11px]">UI-only placeholder; not persisted or sent.</p>
              </div>
              <input
                type="checkbox"
                checked={emailNotifications}
                disabled
                readOnly
                className="w-4 h-4 text-[#D4FF00] rounded border-slate-300 cursor-not-allowed"
              />
            </div>
          </div>
        </Card>

        {/* Application Preferences */}
        <Card
          title="Application Preferences"
          subtitle="General portal display choices"
        >
          <div className="space-y-3 text-xs">
            <div className="flex items-center justify-between p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 opacity-70">
              <div>
                <p className="font-semibold text-slate-800 dark:text-slate-200">
                  Allow Proxy Appeal Workflows <span className="ml-1 text-[10px] font-semibold text-slate-500">(UNSUPPORTED)</span>
                </p>
                <p className="text-slate-500 text-[11px]">No student proxy appeal backend workflow is implemented yet.</p>
              </div>
              <input
                type="checkbox"
                checked={settings.allowProxyAppeal}
                disabled
                readOnly
                className="w-4 h-4 text-[#D4FF00] rounded border-slate-300 cursor-not-allowed"
              />
            </div>
          </div>
        </Card>

        <Button
          type="submit"
          variant="primary"
          disabled={saving || isCloudDemoMode()}
          icon={<Save className="w-4 h-4" />}
        >
          {saving ? 'Saving...' : 'Save System Settings'}
        </Button>
        {isCloudDemoMode() && (
          <CloudDemoBanner compact feature="Saving administrative settings" />
        )}
      </form>
    </div>
  );
};
