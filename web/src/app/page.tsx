import { Architecture } from "@/components/Architecture";
import { Footer } from "@/components/Footer";
import { Header } from "@/components/Header";
import { ReplayCluster } from "@/components/ReplayCluster";
import { SkipLink } from "@/components/SkipLink";
import { StateMachine } from "@/components/StateMachine";

export default function Home() {
  return (
    <>
      <SkipLink />
      <Header />
      <main id="main">
        <ReplayCluster />
        <Architecture />
        <StateMachine />
      </main>
      <Footer />
    </>
  );
}
