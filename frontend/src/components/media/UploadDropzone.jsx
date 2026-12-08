import { useRef } from 'react';
import { UploadCloud } from 'lucide-react';
import styles from './UploadDropzone.module.css';

function UploadDropzone({ onFileSelected, disabled }) {
  const inputRef = useRef(null);

  const handleClick = () => {
    if (!disabled) {
      inputRef.current?.click();
    }
  };

  const handleFileChange = (e) => {
    if (e.target.files && e.target.files.length > 0) {
      onFileSelected(e.target.files[0]);
    }
    // reset input so the same file can be selected again if needed
    e.target.value = null;
  };

  const handleDragOver = (e) => {
    e.preventDefault();
  };

  const handleDrop = (e) => {
    e.preventDefault();
    if (disabled) return;
    
    if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
      onFileSelected(e.dataTransfer.files[0]);
    }
  };

  return (
    <div 
      className={`${styles.dropzone} ${disabled ? styles.disabled : ''}`}
      onClick={handleClick}
      onDragOver={handleDragOver}
      onDrop={handleDrop}
    >
      <input 
        type="file" 
        ref={inputRef} 
        style={{ display: 'none' }} 
        accept="image/jpeg,image/png,image/webp,.jpg,.jpeg,.png,.webp"
        onChange={handleFileChange}
      />
      
      <div className={styles.iconWrapper}>
        <UploadCloud size={32} className={styles.icon} />
      </div>
      <h3 className={styles.title}>Click to upload or drag and drop</h3>
      <p className={styles.subtitle}>JPEG, JPG, PNG or WebP (max. 10 MiB)</p>
      
      <button className={styles.demoBtn} type="button" disabled={disabled}>Select File</button>
    </div>
  );
}

export default UploadDropzone;
