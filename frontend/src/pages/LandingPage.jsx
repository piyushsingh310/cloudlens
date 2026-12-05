import Hero from '../components/landing/Hero';
import ValueProps from '../components/landing/ValueProps';
import HowItWorksAnimation from '../components/landing/HowItWorksAnimation';
import UseCases from '../components/landing/UseCases';
import CTA from '../components/landing/CTA';

function LandingPage() {
  return (
    <div>
      <Hero />
      <ValueProps />
      <HowItWorksAnimation />
      <UseCases />
      <CTA />
    </div>
  );
}

export default LandingPage;
