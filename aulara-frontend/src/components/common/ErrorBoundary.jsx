import { Component } from 'react';

/** Last line of defence: a render error shows a recoverable message instead of a blank screen. */
export class ErrorBoundary extends Component {
  state = { error: null };

  static getDerivedStateFromError(error) {
    return { error };
  }

  componentDidCatch(error, info) {
    console.error('Unhandled UI error:', error, info.componentStack);
  }

  render() {
    if (!this.state.error) return this.props.children;
    return (
      <div role="alert" className="grid min-h-screen place-items-center bg-surface-muted p-6">
        <div className="max-w-md rounded-xl border border-slate-100 bg-surface p-8 text-center shadow-soft">
          <h1 className="text-xl font-semibold text-slate-900">This page ran into a problem</h1>
          <p className="mt-2 text-sm text-slate-600">Go back to the home page and open it again. If it keeps happening, tell your school administrator.</p>
          <button
            type="button"
            onClick={() => window.location.assign('/')}
            className="mt-6 inline-flex h-10 items-center rounded-lg bg-primary-500 px-4 text-sm font-semibold text-primary-on hover:bg-primary-600"
          >
            Back to home
          </button>
        </div>
      </div>
    );
  }
}
