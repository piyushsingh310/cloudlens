import { useState, useEffect, useRef } from 'react';
import { 
  Play, 
  Pause, 
  RotateCcw, 
  ChevronLeft, 
  ChevronRight, 
  Check, 
  Upload, 
  Server, 
  Cloud, 
  Zap, 
  Cpu, 
  Database, 
  Sparkles 
} from 'lucide-react';
import koalaPhoto from '../../assets/_WW236934.jpg';
import styles from './HowItWorksAnimation.module.css';

const STAGES = [
  {
    id: 1,
    role: 'Client Browser',
    title: 'Client Upload Request',
    description: 'The browser initiates the upload flow by requesting a secure pre-signed destination from the API without transferring heavy media bytes through application servers.',
    spec: 'Payload: _WW236934.jpg (5.2 MB) • Client: Web Browser',
    metric: 'Original Size: 5.2 MB',
    icon: Upload
  },
  {
    id: 2,
    role: 'Spring Boot API',
    title: 'Pre-Signed URL Generation',
    description: 'Spring Boot validates tenant permissions and generates a short-lived cryptographic S3 PUT URL with strict checksum and content-type constraints.',
    spec: 'Auth: IAM Pre-Signed • Expiry: 15 minutes',
    metric: 'Token: Validated',
    icon: Server
  },
  {
    id: 3,
    role: 'Direct S3 Ingest',
    title: 'Direct-to-Storage Streaming',
    description: 'The browser streams the photograph directly into the designated Amazon S3 intake bucket, keeping web server memory completely free.',
    spec: 'Protocol: HTTP PUT Direct • Server Load: Zero',
    metric: 'Throughput: Direct S3 Stream',
    icon: Cloud
  },
  {
    id: 4,
    role: 'AWS S3 Events',
    title: 'ObjectCreated Event Trigger',
    description: 'Upon byte write completion, Amazon S3 fires an automated asynchronous event trigger notification directly into the processing pipeline.',
    spec: 'Event: s3:ObjectCreated:Put • Dispatch: Sub-50ms',
    metric: 'Trigger: Dispatched',
    icon: Zap
  },
  {
    id: 5,
    role: 'AWS Lambda Worker',
    title: 'Compression & Safety Scanning',
    description: 'A serverless Lambda worker optimizes the photograph into modern WebP format, reducing file size by 65%, while evaluating content against safety standards.',
    spec: 'Engine: Sharp WebP • Content Safety: Verified Safe',
    metric: 'Compression: -65% (1.8 MB)',
    icon: Cpu
  },
  {
    id: 6,
    role: 'PostgreSQL Registry',
    title: 'Metadata & State Persistence',
    description: 'The database records media dimensions, compression ratios, cryptographic hashes, and safety clearance flags into the persistent registry.',
    spec: 'Database: PostgreSQL • State: COMPLETED',
    metric: 'Cataloged in DB',
    icon: Database
  },
  {
    id: 7,
    role: 'Global Edge CDN',
    title: 'Optimized Asset Delivery',
    description: 'The verified, 65% smaller asset is cached across edge locations for instant low-latency delivery to customer applications and partner galleries.',
    spec: 'Delivered: 1.8 MB WebP • Availability: Global Edge',
    metric: 'Final Asset: Ready',
    icon: Sparkles
  }
];

function HowItWorksAnimation() {
  const [currentStageIndex, setCurrentStageIndex] = useState(0); // 0 to 6
  const [isPlaying, setIsPlaying] = useState(false);
  const [isCompleted, setIsCompleted] = useState(false);
  const autoPlayTimerRef = useRef(null);

  // Play / Pause toggle
  const handleTogglePlay = () => {
    if (isPlaying) {
      setIsPlaying(false);
      clearTimeout(autoPlayTimerRef.current);
    } else {
      if (isCompleted || currentStageIndex === STAGES.length - 1) {
        setCurrentStageIndex(0);
        setIsCompleted(false);
      }
      setIsPlaying(true);
    }
  };

  // Replay from beginning
  const handleReplay = () => {
    clearTimeout(autoPlayTimerRef.current);
    setCurrentStageIndex(0);
    setIsCompleted(false);
    setIsPlaying(true);
  };

  // Manual step navigation
  const handleSelectStage = (index) => {
    clearTimeout(autoPlayTimerRef.current);
    setIsPlaying(false);
    setCurrentStageIndex(index);
    if (index === STAGES.length - 1) {
      setIsCompleted(true);
    } else {
      setIsCompleted(false);
    }
  };

  const handleNext = () => {
    clearTimeout(autoPlayTimerRef.current);
    setIsPlaying(false);
    if (currentStageIndex < STAGES.length - 1) {
      setCurrentStageIndex(prev => prev + 1);
      if (currentStageIndex + 1 === STAGES.length - 1) {
        setIsCompleted(true);
      }
    }
  };

  const handlePrev = () => {
    clearTimeout(autoPlayTimerRef.current);
    setIsPlaying(false);
    setIsCompleted(false);
    if (currentStageIndex > 0) {
      setCurrentStageIndex(prev => prev - 1);
    }
  };

  // Walkthrough playback sequencing with deliberate pauses at each checkpoint
  useEffect(() => {
    if (!isPlaying) return;

    if (currentStageIndex >= STAGES.length - 1) {
      setIsPlaying(false);
      setIsCompleted(true);
      return;
    }

    // 2.8 seconds reading pause at current checkpoint before travelling to next
    autoPlayTimerRef.current = setTimeout(() => {
      setCurrentStageIndex(prev => {
        const nextIndex = prev + 1;
        if (nextIndex >= STAGES.length - 1) {
          setIsPlaying(false);
          setIsCompleted(true);
        }
        return nextIndex;
      });
    }, 2800);

    return () => clearTimeout(autoPlayTimerRef.current);
  }, [isPlaying, currentStageIndex]);

  const activeStage = STAGES[currentStageIndex];
  const progressRatio = currentStageIndex / (STAGES.length - 1);
  const alignedPosition = `calc(49px + (100% - 98px) * ${progressRatio})`;
  const alignedWidth = `calc((100% - 98px) * ${progressRatio})`;

  return (
    <section id="how-it-works" className={`section ${styles.section}`}>
      <div className="container">
        
        {/* Section Header: Clean typography, no unnecessary marketing intro sentence */}
        <div className={styles.header}>
          <h2 className={styles.title}>How It Works</h2>
        </div>

        {/* Walkthrough Toolbar: Play, Pause, Replay, Prev/Next, and Current Stage Indicator */}
        <div className={styles.toolbar}>
          <div className={styles.playbackControls}>
            {!isCompleted ? (
              <button 
                onClick={handleTogglePlay} 
                className={styles.playBtn}
                aria-label={isPlaying ? "Pause walkthrough" : "Play walkthrough"}
              >
                {isPlaying ? <Pause size={15} fill="currentColor" /> : <Play size={15} fill="currentColor" />}
                <span>{isPlaying ? 'Pause' : 'Play Walkthrough'}</span>
              </button>
            ) : (
              <button 
                onClick={handleReplay} 
                className={styles.playBtn}
                aria-label="Replay walkthrough"
              >
                <RotateCcw size={15} />
                <span>Replay</span>
              </button>
            )}

            <div className={styles.stepperGroup}>
              <button 
                onClick={handlePrev} 
                disabled={currentStageIndex === 0}
                className={styles.stepBtn}
                aria-label="Previous checkpoint"
                title="Previous checkpoint"
              >
                <ChevronLeft size={16} />
              </button>
              <span className={styles.stageIndicator}>
                Stage <strong>{currentStageIndex + 1}</strong> of {STAGES.length}
              </span>
              <button 
                onClick={handleNext} 
                disabled={currentStageIndex === STAGES.length - 1}
                className={styles.stepBtn}
                aria-label="Next checkpoint"
                title="Next checkpoint"
              >
                <ChevronRight size={16} />
              </button>
            </div>
          </div>

          <div className={styles.stageNamePill}>
            {activeStage.role}
          </div>
        </div>

        {/* The Horizontal Interactive Roadmap */}
        <div className={styles.roadmapCard}>
          
          <div className={styles.trackWrapper}>
            <div className={styles.trackInner}>
              {/* Horizontal Connecting Path */}
              <div className={styles.pathBackground}></div>
              <div 
                className={styles.pathProgress} 
                style={{ width: alignedWidth }}
              ></div>

              {/* Traveling Rectangular Koala Photograph */}
              <div 
                className={styles.travelerSlot}
                style={{ left: alignedPosition }}
              >
                <div className={styles.koalaFrame}>
                  <img 
                    src={koalaPhoto} 
                    alt="Koala in CloudLens pipeline (_WW236934.jpg)" 
                    className={styles.koalaImg}
                  />
                </div>
              </div>

              {/* 7 Horizontal Checkpoints */}
              <div className={styles.checkpointsRow}>
                {STAGES.map((stage, idx) => {
                  const isActive = idx === currentStageIndex;
                  const isPassed = idx < currentStageIndex;

                  return (
                    <button
                      key={stage.id}
                      onClick={() => handleSelectStage(idx)}
                      className={`
                        ${styles.checkpointNode}
                        ${isActive ? styles.nodeActive : ''}
                        ${isPassed ? styles.nodePassed : ''}
                      `}
                      aria-label={`Checkpoint ${idx + 1}: ${stage.role}`}
                    >
                      <div className={styles.nodeCircle}>
                        {isPassed ? (
                          <Check size={13} strokeWidth={3} className={styles.checkIcon} />
                        ) : (
                          <span className={styles.nodeIndex}>{idx + 1}</span>
                        )}
                      </div>
                      <span className={styles.nodeLabel}>{stage.role}</span>
                    </button>
                  );
                })}
              </div>
            </div>
          </div>

          {/* Focused Stage Information Area (Updates cleanly as image reaches each stage) */}
          <div className={styles.stageDetailsContainer}>
            <div className={styles.detailsHeader}>
              <div className={styles.detailsMeta}>
                <span className={styles.detailsStepTag}>Checkpoint {currentStageIndex + 1}</span>
                <span className={styles.detailsRole}>{activeStage.role}</span>
              </div>
              <span className={styles.detailsMetric}>{activeStage.metric}</span>
            </div>

            <h3 className={styles.stageTitle}>{activeStage.title}</h3>
            <p className={styles.stageDescription}>{activeStage.description}</p>
            
            <div className={styles.stageSpecLine}>
              <span className={styles.specLabel}>Architecture Specification:</span>
              <span className={styles.specValue}>{activeStage.spec}</span>
            </div>
          </div>

        </div>

      </div>
    </section>
  );
}

export default HowItWorksAnimation;
