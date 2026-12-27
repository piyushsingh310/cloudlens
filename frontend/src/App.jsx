import { BrowserRouter, Routes, Route } from 'react-router-dom';
import { AuthProvider } from './context/AuthContext';
import { ThemeProvider } from './context/ThemeContext';
import MainLayout from './layouts/MainLayout';
import LandingPage from './pages/LandingPage';
import ExplorePage from './pages/customer/ExplorePage';
import GalleryViewPage from './pages/customer/GalleryViewPage';
import SavedPage from './pages/customer/SavedPage';
import PartnerLayout from './pages/partner/PartnerLayout';
import PartnerDashboard from './pages/partner/PartnerDashboard';
import PartnerHistory from './pages/partner/PartnerHistory';
import PartnerGalleries from './pages/partner/PartnerGalleries';
import PartnerUpload from './pages/partner/PartnerUpload';
import LoginPage from './pages/auth/LoginPage';
import SignupPage from './pages/auth/SignupPage';
import DemoEnvironment from './demo/DemoEnvironment';
import './App.css';

function App() {
  return (
    <ThemeProvider>
      <AuthProvider>
        <BrowserRouter>
        <div className="app-container">
          <Routes>
            <Route element={<MainLayout />}>
              <Route path="/" element={<LandingPage />} />
              <Route path="/how-it-works" element={<LandingPage />} />
              <Route path="/explore" element={<ExplorePage />} />
              <Route path="/gallery/:id" element={<GalleryViewPage />} />
              <Route path="/gallery/shared/:token" element={<GalleryViewPage />} />
              <Route path="/saved" element={<SavedPage />} />
              
              {/* Partner Routes */}
              <Route path="/partner" element={<PartnerLayout />}>
                <Route index element={<PartnerDashboard />} />
                <Route path="upload" element={<PartnerUpload />} />
                <Route path="history" element={<PartnerHistory />} />
                <Route path="galleries" element={<PartnerGalleries />} />
              </Route>
              
              <Route path="/login" element={<LoginPage />} />
              <Route path="/signup" element={<SignupPage />} />
              <Route path="/demo" element={<DemoEnvironment />} />
            </Route>
          </Routes>
        </div>
        </BrowserRouter>
      </AuthProvider>
    </ThemeProvider>
  );
}

export default App;
