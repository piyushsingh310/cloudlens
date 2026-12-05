import { CloudLightning, ArrowUpRight } from 'lucide-react';
import { Link } from 'react-router-dom';

function Footer() {
  return (
    <footer style={{ 
      borderTop: '1px solid var(--border-color)', 
      padding: '3.5rem 0 3rem', 
      backgroundColor: 'var(--bg-subtle)' 
    }}>
      <div className="container" style={{ 
        display: 'flex', 
        justifyContent: 'space-between', 
        alignItems: 'center',
        flexWrap: 'wrap',
        gap: '1.5rem'
      }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '0.625rem' }}>
          <div style={{
            width: '28px',
            height: '28px',
            borderRadius: 'var(--radius-sm)',
            backgroundColor: 'rgba(124, 58, 237, 0.1)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center'
          }}>
            <CloudLightning size={16} color="var(--primary-color)" />
          </div>
          <span style={{ fontWeight: 700, fontSize: '0.95rem', color: 'var(--text-primary)', letterSpacing: '-0.01em' }}>
            CloudLens
          </span>
          <span style={{ color: 'var(--text-tertiary)', fontSize: '0.875rem', marginLeft: '0.5rem' }}>
            &copy; {new Date().getFullYear()} CloudLens Inc. All rights reserved.
          </span>
        </div>
        
        <div style={{ display: 'flex', gap: '1.75rem', alignItems: 'center' }}>
          <Link to="/explore" style={{ color: 'var(--text-secondary)', fontSize: '0.875rem', fontWeight: 500 }}>
            Explore
          </Link>
          <a href="#how-it-works" style={{ color: 'var(--text-secondary)', fontSize: '0.875rem', fontWeight: 500 }}>
            Architecture
          </a>
          <Link to="/demo" style={{ color: 'var(--text-secondary)', fontSize: '0.875rem', fontWeight: 500 }}>
            Interactive Demo
          </Link>
          <span style={{ width: '1px', height: '14px', backgroundColor: 'var(--border-color)' }}></span>
          <a href="#" style={{ color: 'var(--text-tertiary)', fontSize: '0.875rem' }}>Terms</a>
          <a href="#" style={{ color: 'var(--text-tertiary)', fontSize: '0.875rem' }}>Privacy</a>
        </div>
      </div>
    </footer>
  );
}

export default Footer;
