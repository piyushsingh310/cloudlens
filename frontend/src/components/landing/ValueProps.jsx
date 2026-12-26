import styles from './ValueProps.module.css';

function ValueProps() {
  return (
    <section className={`section ${styles.section}`}>
      <div className="container">
        <div className={styles.header}>
          <h2 className={styles.title}>Why CloudLens?</h2>
          <p className={styles.subtitle}>
            Building scalable apps is hard when you have to manage heavy media pipelines.
            We handle the ingestion, safety, and optimization so you don't have to.
          </p>
        </div>

        <div className={styles.grid}>
          {/* Card 1: Media Optimization */}
          <div className={styles.card}>
            <div className={styles.visualContainer}>
              <div className={styles.optimizationVisual}>
                <div className={styles.boxLarge}>
                  <span>5MB</span>
                </div>
                <svg className={styles.arrowIcon} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><line x1="5" y1="12" x2="19" y2="12"></line><polyline points="12 5 19 12 12 19"></polyline></svg>
                <div className={styles.boxSmall}>
                  <span>1MB</span>
                </div>
              </div>
            </div>
            <h3 className={styles.cardTitle}>Media Optimization</h3>
            <p className={styles.cardDesc}>
              Large media increases storage and transfer burden. We automatically compress assets while preserving visual quality.
            </p>
          </div>

          {/* Card 2: Content Safety */}
          <div className={styles.card}>
            <div className={styles.visualContainer}>
              <div className={styles.safetyVisual}>
                <div className={styles.imagePlaceholder}>
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2"><rect x="3" y="3" width="18" height="18" rx="2" ry="2"></rect><circle cx="8.5" cy="8.5" r="1.5"></circle><polyline points="21 15 16 10 5 21"></polyline></svg>
                </div>
                <div className={styles.shieldOverlay}>
                  <svg viewBox="0 0 24 24" fill="var(--success-color)" stroke="var(--surface-color)" strokeWidth="2"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"></path></svg>
                </div>
              </div>
            </div>
            <h3 className={styles.cardTitle}>Content Safety</h3>
            <p className={styles.cardDesc}>
              Uploaded content may require safety checks. We automatically screen uploads to ensure a safe environment for your users.
            </p>
          </div>

          {/* Card 3: Cloud Processing */}
          <div className={styles.card}>
            <div className={styles.visualContainer}>
              <div className={styles.cloudVisual}>
                <svg className={styles.cloudIcon} viewBox="0 0 24 24" fill="var(--primary-color)" stroke="none"><path d="M17.5 19c9.5 0 9.5-14-1-14c-1.5-6-10.5-6-12 0c-9.5 0-9.5 14 1 14h12z"></path></svg>
                <div className={styles.processingDots}>
                  <span></span><span></span><span></span>
                </div>
              </div>
            </div>
            <h3 className={styles.cardTitle}>Cloud Processing</h3>
            <p className={styles.cardDesc}>
              Cloud automation processes media without making your main application handle heavy image manipulation.
            </p>
          </div>
        </div>
      </div>
    </section>
  );
}

export default ValueProps;
