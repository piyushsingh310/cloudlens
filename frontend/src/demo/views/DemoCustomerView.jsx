import { useState } from 'react';
import { useDemo } from '../DemoContext';
import HorizontalGallery from '../../components/media/HorizontalGallery';
import MediaLightbox from '../../components/media/MediaLightbox';
import styles from './DemoCustomerView.module.css';

function DemoCustomerView() {
  const { demoPartners, demoMedia } = useDemo();
  const [selectedMedia, setSelectedMedia] = useState(null);

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <h1 className={styles.title}>Explore Public Galleries</h1>
        <p className={styles.subtitle}>Discover optimized media from CloudLens partners.</p>
      </div>

      <div className={styles.galleries}>
        {demoPartners.map(partner => {
          const partnerMedia = demoMedia.filter(m => m.partnerId === partner.id);
          return (
            <div key={partner.id} className={styles.partnerSection}>
              <div className={styles.partnerHeader}>
                <h2 className={styles.partnerName}>{partner.name}</h2>
                <span className={styles.partnerType}>{partner.type}</span>
              </div>
              <HorizontalGallery 
                items={partnerMedia} 
                showStatus={false} 
                onImageClick={(item) => setSelectedMedia(item)} 
              />
            </div>
          );
        })}
      </div>

      <MediaLightbox 
        isOpen={!!selectedMedia} 
        onClose={() => setSelectedMedia(null)} 
        media={selectedMedia} 
        role="CUSTOMER" 
        isDemo
      />
    </div>
  );
}

export default DemoCustomerView;
