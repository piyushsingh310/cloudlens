import { createContext, useContext, useEffect, useState } from 'react';
import {
  api,
  TOKEN_STORAGE_KEY,
  USER_STORAGE_KEY,
  getAuthToken,
  clearAuthStorage,
  setUnauthorizedHandler,
} from '../services/api';

const AuthContext = createContext();

function loadStoredUser() {
  try {
    const token = getAuthToken();
    const rawUser = sessionStorage.getItem(USER_STORAGE_KEY);
    if (!token || !rawUser) {
      clearAuthStorage();
      return null;
    }
    const parsed = JSON.parse(rawUser);
    if (!parsed || typeof parsed !== 'object' || !parsed.role) {
      clearAuthStorage();
      return null;
    }
    return parsed;
  } catch {
    clearAuthStorage();
    return null;
  }
}

function mapAuthResponseToUser(authResponse) {
  return {
    id: authResponse.userId,
    name: authResponse.name,
    email: authResponse.email,
    role: authResponse.role,
    authProvider: authResponse.authProvider,
  };
}

export function AuthProvider({ children }) {
  const [user, setUser] = useState(loadStoredUser);

  // Local development state for saved images
  const [savedMediaIds, setSavedMediaIds] = useState(new Set());

  useEffect(() => {
    setUnauthorizedHandler(() => {
      setUser(null);
      setSavedMediaIds(new Set());
    });
    return () => setUnauthorizedHandler(null);
  }, []);

  const persistSession = (authResponse) => {
    if (!authResponse?.token) {
      throw new Error('Authentication response did not include a token.');
    }
    const userData = mapAuthResponseToUser(authResponse);
    sessionStorage.setItem(TOKEN_STORAGE_KEY, authResponse.token);
    sessionStorage.setItem(USER_STORAGE_KEY, JSON.stringify(userData));
    setUser(userData);
    return userData;
  };

  const login = async (email, password) => {
    const response = await api.post(
      '/api/auth/login',
      { email, password },
      { skipAuth: true }
    );
    return persistSession(response);
  };

  const signup = async (name, email, password, role) => {
    const response = await api.post(
      '/api/auth/signup',
      { name, email, password, role },
      { skipAuth: true }
    );
    return persistSession(response);
  };

  const googleLogin = async (idToken) => {
    const response = await api.post(
      '/api/auth/google',
      { idToken },
      { skipAuth: true }
    );
    return persistSession(response);
  };

  const logout = () => {
    clearAuthStorage();
    setUser(null);
    setSavedMediaIds(new Set());
  };

  const toggleSavedMedia = (mediaId) => {
    setSavedMediaIds(prev => {
      const next = new Set(prev);
      if (next.has(mediaId)) {
        next.delete(mediaId);
      } else {
        next.add(mediaId);
      }
      return next;
    });
  };

  const isMediaSaved = (mediaId) => savedMediaIds.has(mediaId);

  return (
    <AuthContext.Provider value={{
      user,
      login,
      signup,
      googleLogin,
      logout,
      savedMediaIds,
      toggleSavedMedia,
      isMediaSaved
    }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
}
