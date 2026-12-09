import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { GoogleLogin } from '@react-oauth/google';
import * as Icons from 'lucide-react';
import { apiFetch } from '../api';

export default function Login() {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [otp, setOtp] = useState('');
  const [error, setError] = useState('');
  const [loginMode, setLoginMode] = useState<'SELECT' | 'PASSWORD' | 'OTP_VERIFY' | 'DEVICE_OTP'>('SELECT');
  const [isLoading, setIsLoading] = useState(false);
  const navigate = useNavigate();

  const handleSuccessRedirect = (data: any, userEmail: string) => {
    // Clear only session auth keys to avoid wiping offline restaurant and order cache
    ['token', 'refreshToken', 'username', 'role', 'industryType', 'companySlug', 'companyName', 'companyLogo'].forEach(k => localStorage.removeItem(k));
    localStorage.setItem('token', data.token);
    if (data.refreshToken) localStorage.setItem('refreshToken', data.refreshToken);
    localStorage.setItem('username', userEmail);
    if (data.role) localStorage.setItem('role', data.role);
    if (data.industryType) localStorage.setItem('industryType', data.industryType);
    if (data.companySlug) localStorage.setItem('companySlug', data.companySlug);
    if (data.companyName) localStorage.setItem('companyName', data.companyName);
    if (data.companyLogo) localStorage.setItem('companyLogo', data.companyLogo);

    if (data.role === 'Master Admin') {
      navigate('/dashboard');
    } else if (data.industryType === 'Restaurant') {
      navigate('/res-dashboard');
    } else {
      navigate('/welcome');
    }
  };

  const getDeviceId = () => {
    let deviceId = localStorage.getItem('deviceId');
    if (!deviceId) {
      deviceId = Math.random().toString(36).substring(2, 15) + Date.now().toString(36);
      localStorage.setItem('deviceId', deviceId);
    }
    return deviceId;
  };

  const handlePasswordLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');
    setIsLoading(true);
    try {
      const res = await apiFetch('/api/auth/login-password', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ email, password, deviceId: getDeviceId() })
      });
      const data = await res.json().catch(() => null);
      if (res.ok && data) {
        if (data.requiresDeviceOtp) {
          setLoginMode('DEVICE_OTP');
        } else {
          handleSuccessRedirect(data, email);
        }
      } else {
        setError(data?.message || (res.status === 502 ? 'Server gateway error (502). Retrying...' : 'Login failed'));
      }
    } catch (err: any) {
      setError(err?.message || 'Network error');
    } finally {
      setIsLoading(false);
    }
  };

  const handleRequestOtp = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!email) {
      setError('Please enter your email first');
      return;
    }
    setError('');
    setIsLoading(true);
    try {
      const res = await apiFetch('/api/auth/request-otp', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ email })
      });
      const data = await res.json().catch(() => null);
      if (res.ok && data) {
        setLoginMode('OTP_VERIFY');
      } else {
        setError(data?.message || 'Failed to request OTP');
      }
    } catch (err: any) {
      setError(err?.message || 'Network error');
    } finally {
      setIsLoading(false);
    }
  };

  const handleVerifyOtp = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');
    setIsLoading(true);
    try {
      const res = await apiFetch('/api/auth/verify-otp', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ email, otp, deviceId: getDeviceId() })
      });
      const data = await res.json().catch(() => null);
      if (res.ok && data) {
        if (data.requiresDeviceOtp) {
          setLoginMode('DEVICE_OTP');
          setOtp(''); // clear OTP for next step
        } else {
          handleSuccessRedirect(data, email);
        }
      } else {
        setError(data?.message || 'Invalid OTP');
      }
    } catch (err: any) {
      setError(err?.message || 'Network error');
    } finally {
      setIsLoading(false);
    }
  };

  const handleVerifyDeviceOtp = async (e: React.FormEvent) => {
    e.preventDefault();
    setError('');
    setIsLoading(true);
    try {
      const res = await apiFetch('/api/auth/verify-device-otp', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ email, otp, deviceId: getDeviceId() })
      });
      const data = await res.json().catch(() => null);
      if (res.ok && data) {
        handleSuccessRedirect(data, email);
      } else {
        setError(data?.message || 'Invalid OTP');
      }
    } catch (err: any) {
      setError(err?.message || 'Network error');
    } finally {
      setIsLoading(false);
    }
  };

  const handleGoogleSuccess = async (credentialResponse: any) => {
    setError('');
    
    if (!credentialResponse || !credentialResponse.credential) {
      setError('Google Login failed: Missing credential. Ensure your origin is authorized in Google Cloud Console.');
      return;
    }

    setIsLoading(true);
    try {
      const res = await apiFetch('/api/auth/google', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ token: credentialResponse.credential, deviceId: getDeviceId() })
      });
      const data = await res.json();
      if (res.ok) {
        if (data.requiresDeviceOtp) {
          setEmail(data.email);
          setLoginMode('DEVICE_OTP');
        } else {
          handleSuccessRedirect(data, data.email);
        }
      } else {
        setError(data.message || 'No user found for this Google account.');
      }
    } catch (err) {
      setError('Network error');
    } finally {
      setIsLoading(false);
    }
  };

  return (
    <div style={{ display: 'flex', height: '100vh', width: '100vw', backgroundColor: '#ffffff', fontFamily: 'system-ui, -apple-system, sans-serif' }}>
      
      {/* Left Side: Form */}
      <div className="login-form-container" style={{ flex: '1', display: 'flex', flexDirection: 'column', justifyContent: 'center', alignItems: 'center', padding: '2rem' }}>
        <div style={{ width: '100%', maxWidth: '380px' }}>
          
          {/* Mobile-only Logo Banner */}
          <div className="mobile-only-logo" style={{ display: 'none', alignItems: 'center', gap: '0.75rem', marginBottom: '1.75rem', justifyContent: 'center' }}>
            <img src="/billipop_logo.jpg" alt="BilliPoP Logo" style={{ width: '46px', height: '46px', borderRadius: '50%', objectFit: 'cover', boxShadow: '0 2px 8px rgba(232, 130, 25, 0.25)' }} />
            <div>
              <div style={{ fontSize: '1.4rem', fontWeight: 800, lineHeight: 1.1 }}>
                <span style={{ color: '#E88219' }}>Billi</span><span style={{ color: '#1e293b' }}>PoP</span>
              </div>
              <span style={{ fontSize: '0.62rem', fontWeight: 600, color: '#E88219', textTransform: 'uppercase', letterSpacing: '0.04em' }}>
                Every Bill A Little Easier
              </span>
            </div>
          </div>

          <div style={{ marginBottom: '2rem' }}>
            <h1 style={{ fontSize: '1.5rem', fontWeight: 'bold', color: '#111827', margin: '0 0 0.5rem 0' }}>
              {loginMode === 'OTP_VERIFY' ? 'Check your email' : 'Sign In'}
            </h1>
            <p style={{ color: '#6b7280', fontSize: '0.875rem', margin: 0 }}>
              {loginMode === 'OTP_VERIFY' ? `We sent a 6-digit code to ${email}` : 'Choose a method to access your workspace'}
            </p>
          </div>

          {error && (
            <div style={{ padding: '0.75rem', backgroundColor: '#fee2e2', color: '#ef4444', borderRadius: '6px', fontSize: '0.875rem', marginBottom: '1.5rem', textAlign: 'center' }}>
              {error}
            </div>
          )}

          {loginMode === 'SELECT' && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
              
              <div style={{ display: 'flex', justifyContent: 'center' }}>
                <GoogleLogin
                  onSuccess={handleGoogleSuccess}
                  onError={() => setError('Google Login Failed')}
                  theme="outline"
                  size="large"
                  text="signin_with"
                  shape="rectangular"
                  logo_alignment="left"
                  width="380"
                />
              </div>

              <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', margin: '0.5rem 0' }}>
                <div style={{ flex: 1, height: '1px', backgroundColor: '#e5e7eb' }}></div>
                <span style={{ fontSize: '0.75rem', color: '#9ca3af', fontWeight: 500, letterSpacing: '0.05em' }}>OR CONTINUE WITH EMAIL</span>
                <div style={{ flex: 1, height: '1px', backgroundColor: '#e5e7eb' }}></div>
              </div>

              <form onSubmit={handleRequestOtp} style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: '500', color: '#374151', marginBottom: '0.5rem' }}>Email address</label>
                  <input 
                    type="email" 
                    placeholder="name@company.com" 
                    value={email} 
                    onChange={e => setEmail(e.target.value)} 
                    required 
                    style={{ width: '100%', padding: '0.875rem', borderRadius: '6px', border: '1px solid #d1d5db', boxSizing: 'border-box', outline: 'none' }}
                  />
                </div>
                
                <button type="submit" disabled={isLoading} style={{ width: '100%', padding: '0.875rem', backgroundColor: '#E88219', color: 'white', border: 'none', borderRadius: '6px', cursor: isLoading ? 'not-allowed' : 'pointer', fontWeight: '600', fontSize: '1rem', transition: 'background-color 0.2s', boxShadow: '0 2px 8px rgba(232, 130, 25, 0.25)' }}>
                  {isLoading ? 'Sending...' : 'Send OTP Login Code'}
                </button>

                <button type="button" onClick={() => setLoginMode('PASSWORD')} style={{ width: '100%', padding: '0.875rem', backgroundColor: 'transparent', color: '#374151', border: '1px solid #d1d5db', borderRadius: '6px', cursor: 'pointer', fontWeight: '600', fontSize: '1rem', transition: 'background-color 0.2s' }}>
                  Sign in with Password
                </button>
              </form>
            </div>
          )}

          {loginMode === 'PASSWORD' && (
            <form onSubmit={handlePasswordLogin} style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
              <div>
                <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: '500', color: '#374151', marginBottom: '0.5rem' }}>Email address</label>
                <input 
                  type="email" 
                  placeholder="name@company.com" 
                  value={email} 
                  onChange={e => setEmail(e.target.value)} 
                  required 
                  style={{ width: '100%', padding: '0.875rem', borderRadius: '6px', border: '1px solid #d1d5db', boxSizing: 'border-box', outline: 'none' }}
                />
              </div>
              
              <div>
                <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: '500', color: '#374151', marginBottom: '0.5rem' }}>Password</label>
                <div style={{ position: 'relative' }}>
                  <input 
                    type={showPassword ? 'text' : 'password'} 
                    placeholder="••••••••" 
                    value={password} 
                    onChange={e => setPassword(e.target.value)} 
                    required 
                    style={{ width: '100%', padding: '0.875rem 2.75rem 0.875rem 0.875rem', borderRadius: '6px', border: '1px solid #d1d5db', boxSizing: 'border-box', outline: 'none' }}
                  />
                  <button 
                    type="button" 
                    onClick={() => setShowPassword(!showPassword)}
                    aria-label={showPassword ? 'Hide password' : 'Show password'}
                    style={{ position: 'absolute', right: '12px', top: '50%', transform: 'translateY(-50%)', background: 'none', border: 'none', cursor: 'pointer', color: '#6b7280', display: 'flex', alignItems: 'center', padding: '4px' }}
                  >
                    {showPassword ? <Icons.EyeOff size={18} /> : <Icons.Eye size={18} />}
                  </button>
                </div>
              </div>

              <button type="submit" disabled={isLoading} style={{ width: '100%', padding: '0.875rem', backgroundColor: '#E88219', color: 'white', border: 'none', borderRadius: '6px', cursor: isLoading ? 'not-allowed' : 'pointer', fontWeight: '600', fontSize: '1rem', marginTop: '0.5rem', boxShadow: '0 2px 8px rgba(232, 130, 25, 0.25)' }}>
                {isLoading ? 'Signing in...' : 'Sign In'}
              </button>
              
              <button type="button" onClick={() => setLoginMode('SELECT')} style={{ background: 'none', border: 'none', color: '#6b7280', fontSize: '0.875rem', cursor: 'pointer', marginTop: '0.5rem', textDecoration: 'underline' }}>
                Back to other options
              </button>
            </form>
          )}

          {loginMode === 'OTP_VERIFY' && (
            <form onSubmit={handleVerifyOtp} style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
              <div>
                <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: '500', color: '#374151', marginBottom: '0.5rem' }}>6-Digit OTP</label>
                <input 
                  type="text" 
                  placeholder="123456" 
                  value={otp} 
                  onChange={e => setOtp(e.target.value.replace(/\D/g, '').slice(0, 6))} 
                  required 
                  style={{ width: '100%', padding: '0.875rem', borderRadius: '6px', border: '1px solid #d1d5db', boxSizing: 'border-box', outline: 'none', textAlign: 'center', fontSize: '1.25rem', letterSpacing: '0.25rem' }}
                />
              </div>

              <button type="submit" disabled={isLoading} style={{ width: '100%', padding: '0.875rem', backgroundColor: '#E88219', color: 'white', border: 'none', borderRadius: '6px', cursor: isLoading ? 'not-allowed' : 'pointer', fontWeight: '600', fontSize: '1rem', marginTop: '0.5rem', boxShadow: '0 2px 8px rgba(232, 130, 25, 0.25)' }}>
                {isLoading ? 'Verifying...' : 'Verify & Continue'}
              </button>
              
              <button type="button" onClick={() => setLoginMode('SELECT')} style={{ background: 'none', border: 'none', color: '#6b7280', fontSize: '0.875rem', cursor: 'pointer', marginTop: '0.5rem', textDecoration: 'underline' }}>
                Use a different method
              </button>
            </form>
          )}

          {loginMode === 'DEVICE_OTP' && (
            <form onSubmit={handleVerifyDeviceOtp} style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
              <div style={{ padding: '0.75rem', backgroundColor: '#FFF7ED', color: '#C2410C', borderRadius: '6px', fontSize: '0.875rem', textAlign: 'center', border: '1px solid #FFEDD5' }}>
                You are logging in from a new unrecognized device. Please check your email for a verification code to authorize this device.
              </div>
              
              <div>
                <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: '500', color: '#374151', marginBottom: '0.5rem' }}>6-Digit Device Authorization Code</label>
                <input 
                  type="text" 
                  placeholder="123456" 
                  value={otp} 
                  onChange={e => setOtp(e.target.value.replace(/\D/g, '').slice(0, 6))} 
                  required 
                  style={{ width: '100%', padding: '0.875rem', borderRadius: '6px', border: '1px solid #d1d5db', boxSizing: 'border-box', outline: 'none', textAlign: 'center', fontSize: '1.25rem', letterSpacing: '0.25rem' }}
                />
              </div>

              <button type="submit" disabled={isLoading} style={{ width: '100%', padding: '0.875rem', backgroundColor: '#E88219', color: 'white', border: 'none', borderRadius: '6px', cursor: isLoading ? 'not-allowed' : 'pointer', fontWeight: '600', fontSize: '1rem', marginTop: '0.5rem', boxShadow: '0 2px 8px rgba(232, 130, 25, 0.25)' }}>
                {isLoading ? 'Verifying Device...' : 'Authorize Device & Continue'}
              </button>
              
              <button type="button" onClick={() => setLoginMode('SELECT')} style={{ background: 'none', border: 'none', color: '#6b7280', fontSize: '0.875rem', cursor: 'pointer', marginTop: '0.5rem', textDecoration: 'underline' }}>
                Cancel
              </button>
            </form>
          )}

          <p style={{ fontSize: '0.75rem', color: '#9ca3af', textAlign: 'center', marginTop: '3rem', lineHeight: '1.5' }}>
            By continuing, you confirm you agree to BilliPoP terms of service and privacy policy.
          </p>
        </div>
      </div>

      {/* Right Side: Branding (hidden on small screens, flex on large) */}
      <div className="login-branding-panel" style={{ flex: '1', display: 'flex', flexDirection: 'column', justifyContent: 'center', padding: '4rem', backgroundColor: '#FDF8F5', borderLeft: '1px solid #FDE6D2' }}>
        <div style={{ maxWidth: '480px', margin: '0 auto' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', marginBottom: '1.5rem' }}>
            <img src="/billipop_logo.jpg" alt="BilliPoP Logo" style={{ width: '56px', height: '56px', borderRadius: '50%', objectFit: 'cover', boxShadow: '0 4px 12px rgba(232, 130, 25, 0.3)' }} />
            <div>
              <h2 style={{ fontSize: '1.75rem', fontWeight: 800, color: '#0f172a', margin: 0, letterSpacing: '-0.02em' }}>
                <span style={{ color: '#E88219' }}>Billi</span><span style={{ color: '#1e293b' }}>PoP</span>
              </h2>
              <span style={{ fontSize: '0.75rem', fontWeight: 600, color: '#E88219', letterSpacing: '0.08em', textTransform: 'uppercase' }}>
                Every Bill A Little Easier
              </span>
            </div>
          </div>
          
          <h3 style={{ fontSize: '2rem', fontWeight: '700', color: '#0f172a', marginBottom: '1.25rem', lineHeight: '1.2' }}>
            Welcome to effortless management
          </h3>
          
          <p style={{ fontSize: '1rem', color: '#475569', lineHeight: '1.6', marginBottom: '1.25rem' }}>
            BilliPoP is a complete restaurant & retail management platform dedicated to you and your teams. Built with fast billing, intelligent kitchen order management, and real-time inventory tracking.
          </p>
          
          <p style={{ fontSize: '1rem', color: '#475569', lineHeight: '1.6', marginBottom: '1.5rem' }}>
            Track sales, manage staff shifts, monitor stock movements, and streamline orders seamlessly across all your branches.
          </p>
          
          <p style={{ fontSize: '1rem', fontWeight: '700', color: '#E88219' }}>
            Let's begin.
          </p>
        </div>
      </div>
      
    </div>
  );
}
