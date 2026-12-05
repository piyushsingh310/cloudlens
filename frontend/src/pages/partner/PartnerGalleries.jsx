import { mockGalleries, mockPartners } from '../../data/mockData';
import Card from '../../components/common/Card';
import Button from '../../components/common/Button';
import { Share2, Lock, Globe } from 'lucide-react';
import styles from './PartnerGalleries.module.css';

function PartnerGalleries() {
  const partnerId = mockPartners[0].id;
  const myGalleries = mockGalleries.filter(g => g.partnerId === partnerId);

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <div>
          <h1 className={styles.title}>Galleries</h1>
          <p className={styles.subtitle}>Manage your media collections and public links.</p>
        </div>
        <Button>Create Gallery</Button>
      </div>

      <div className={styles.grid}>
        {myGalleries.map(gallery => (
          <Card key={gallery.id} className={styles.card}>
            <div className={styles.cardHeader}>
              <h3 className={styles.galleryName}>{gallery.name}</h3>
              {gallery.isPublic ? (
                <span className={`${styles.badge} ${styles.publicBadge}`}><Globe size={12}/> Public</span>
              ) : (
                <span className={`${styles.badge} ${styles.privateBadge}`}><Lock size={12}/> Private</span>
              )}
            </div>
            
            <p className={styles.count}>{gallery.itemCount} items</p>
            
            <div className={styles.actions}>
              <Button variant="secondary" size="sm">Manage</Button>
              <Button variant="ghost" size="sm" onClick={() => alert('Demo: Share link copied to clipboard!')}>
                <Share2 size={16} /> Copy Link
              </Button>
            </div>
          </Card>
        ))}
      </div>
    </div>
  );
}

export default PartnerGalleries;
