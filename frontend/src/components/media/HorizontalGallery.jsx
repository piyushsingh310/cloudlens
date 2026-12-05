import MediaThumbnail from './MediaThumbnail';
import styles from './HorizontalGallery.module.css';

function HorizontalGallery({ title, items, onImageClick, showStatus = true }) {
  if (!items || items.length === 0) return null;

  return (
    <div className={styles.galleryWrapper}>
      {title && <h3 className={styles.galleryTitle}>{title}</h3>}
      <div className={styles.scrollContainer}>
        {items.map((item) => (
          <MediaThumbnail 
            key={item.id} 
            item={item} 
            showStatus={showStatus}
            onClick={() => onImageClick && onImageClick(item)} 
          />
        ))}
      </div>
    </div>
  );
}

export default HorizontalGallery;
