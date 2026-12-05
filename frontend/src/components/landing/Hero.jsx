import { Link } from 'react-router-dom';
import { ArrowRight, Play } from 'lucide-react';
import styles from './Hero.module.css';

function Hero() {
  return (
    <section className={styles.heroSection}>
      <div className={styles.backgroundGrid}></div>
      
      <div className={`container ${styles.heroContainer}`}>
        <div className={styles.heroContent}>
          <h1 className={styles.title}>
            Optimize &amp; secure your media{' '}
            <span className={styles.highlightWrapper}>
              <span className={styles.highlight}>in the cloud.</span>
            </span>
          </h1>
          
          <p className={styles.subtitle}>
            CloudLens processes your uploads directly in the cloud, automatically compressing assets 
            while preserving quality, and performing essential content-safety checks before delivery.
          </p>
          
          <div className={styles.actions}>
            <Link to="/explore" className={styles.primaryBtn}>
              <span>Explore CloudLens</span>
              <ArrowRight size={17} className={styles.btnIcon} />
            </Link>
            <a href="#how-it-works" className={styles.secondaryBtn}>
              <Play size={15} className={styles.secondaryBtnIcon} fill="currentColor" />
              <span>See How it Works</span>
            </a>
          </div>
        </div>
      </div>
    </section>
  );
}

export default Hero;
