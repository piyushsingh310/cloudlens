import { Link } from 'react-router-dom';
import styles from './CTA.module.css';

function CTA() {
  return (
    <section className={`section ${styles.section}`}>
      <div className={`container ${styles.container}`}>
        <h2 className={styles.title}>Ready to optimize your media?</h2>
        <p className={styles.subtitle}>
          Join the developers and platforms trusting CloudLens for their media infrastructure.
        </p>
        <div className={styles.actions}>
          <Link to="/explore" className={styles.primaryBtn}>Explore CloudLens</Link>
          <Link to="/demo" className={styles.secondaryBtn}>Try Demo</Link>
        </div>
      </div>
    </section>
  );
}

export default CTA;
