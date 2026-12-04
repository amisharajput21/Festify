
import React, { useEffect, useState } from 'react';
import { organizerEventService } from '../services/api';
import { useAuth } from '../context/AuthContext';

const initialForm = {
  title: '',
  description: '',
  category: 'Music',
  city: '',
  venue: '',
  eventDate: '',
  startingPrice: '',
  imageUrl: '',
  featured: false
};

const OrganizerDashboardPage = () => {
  const { user } = useAuth();

  const [events, setEvents] = useState([]);
  const [myRequests, setMyRequests] = useState([]);
  const [requestsLoading, setRequestsLoading] = useState(false);
  const [requestsError, setRequestsError] = useState('');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [deletingId, setDeletingId] = useState(null);
  const [error, setError] = useState('');
  const [success, setSuccess] = useState('');
  const [showForm, setShowForm] = useState(false);
  const [editingId, setEditingId] = useState(null);
  const [form, setForm] = useState(initialForm);

  const [selectedImage, setSelectedImage] = useState(null);
  const [imagePreview, setImagePreview] = useState('');

  useEffect(() => {
    return () => {
      if (imagePreview.startsWith('blob:')) {
        URL.revokeObjectURL(imagePreview);
      }
    };
  }, [imagePreview]);

  const loadEvents = async () => {
    try {
      setLoading(true);
      setError('');

      const data = await organizerEventService.getMyEvents();
      setEvents(data);
    } catch (err) {
      setError(err.message || 'Events load nahi ho paaye.');
    } finally {
      setLoading(false);
    }
  };

  const loadMyRequests = async () => {
    try {
      setRequestsLoading(true);
      setRequestsError('');
      const data = await organizerEventService.getMyRequests();
      setMyRequests(data);
    } catch (err) {
      setRequestsError(err.message || 'Request history load nahi ho paayi.');
    } finally {
      setRequestsLoading(false);
    }
  };

  useEffect(() => {
    loadEvents();
    loadMyRequests();
  }, []);

  const handleChange = (e) => {
    const { name, value, type, checked } = e.target;

    setForm((previous) => ({
      ...previous,
      [name]: type === 'checkbox' ? checked : value
    }));
  };

  const handleImageChange = (e) => {
    const file = e.target.files?.[0];

    if (!file) return;

    if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
      setError('Only JPG, PNG and WebP images are allowed.');
      setSelectedImage(null);
      setImagePreview('');
      e.target.value = '';
      return;
    }

    if (file.size > 5 * 1024 * 1024) {
      setError('Image size must not exceed 5 MB.');
      setSelectedImage(null);
      setImagePreview('');
      e.target.value = '';
      return;
    }

    setError('');
    setSuccess('');
    setSelectedImage(file);
    setImagePreview(URL.createObjectURL(file));
  };

  const resetImageSelection = () => {
    setSelectedImage(null);
    setImagePreview('');
  };

  const openCreateForm = () => {
    setEditingId(null);
    setForm(initialForm);
    resetImageSelection();
    setShowForm(true);
    setError('');
    setSuccess('');
  };

  const openEditForm = (event) => {
    setEditingId(event.id);

    setForm({
      title: event.title || '',
      description: event.description || '',
      category: event.category || 'Music',
      city: event.city || '',
      venue: event.location || '',
      eventDate: event.date ? event.date.slice(0, 16) : '',
      startingPrice: event.price ?? '',
      imageUrl: event.image || '',
      featured: event.isFeatured || false
    });

    resetImageSelection();
    setShowForm(true);
    setError('');
    setSuccess('');
  };

  const closeForm = () => {
    setShowForm(false);
    setForm(initialForm);
    resetImageSelection();
    setEditingId(null);
    setError('');
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    setSuccess('');

    if (
      !form.title.trim() ||
      !form.city.trim() ||
      !form.venue.trim() ||
      !form.eventDate ||
      form.startingPrice === ''
    ) {
      setError('Please saari required details fill karo.');
      return;
    }

    const price = Number(form.startingPrice);

    if (!Number.isFinite(price) || price < 0) {
      setError('Valid ticket price enter karo.');
      return;
    }

    const eventData = {
      ...form,
      title: form.title.trim(),
      city: form.city.trim(),
      venue: form.venue.trim(),
      imageUrl: form.imageUrl.trim(),
      startingPrice: price,
      eventDate: form.eventDate.length === 16
        ? `${form.eventDate}:00`
        : form.eventDate
    };

    try {
      setSaving(true);

      if (selectedImage) {
        eventData.imageUrl =
          await organizerEventService.uploadEventImage(selectedImage);
      }

      if (editingId) {
        await organizerEventService.updateEvent(editingId, eventData);
      } else {
        await organizerEventService.createEvent(eventData);
      }

      setShowForm(false);
      setForm(initialForm);
      resetImageSelection();
      setEditingId(null);

      setSuccess(
        editingId
          ? 'Event updated successfully!'
          : 'Event submitted successfully! Admin approval is pending.'
      );

      await loadEvents();
      await loadMyRequests();
    } catch (err) {
      setError(err.message || 'Event save nahi ho paaya.');
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async (event) => {
    const confirmed = window.confirm(
      `Are you sure you want to request deletion of "${event.title}"?\n\nYour request will be sent to the admin for approval. The event will remain visible until the admin approves the request.`
    );

    if (!confirmed) return;

    try {
      setError('');
      setSuccess('');
      setDeletingId(event.id);

      await organizerEventService.deleteEvent(event.id);

      setSuccess(
        'Deletion request sent successfully! You can track its status below.'
      );
      await loadMyRequests();
    } catch (err) {
      setError(
        err.message || 'Event deletion request nahi bheji ja saki.'
      );
    } finally {
      setDeletingId(null);
    }
  };

  const requestStatusClass = (status) => {
    if (status === 'ACCEPTED') return 'bg-green-500/15 text-green-300 border-green-500/30';
    if (status === 'REJECTED') return 'bg-red-500/15 text-red-300 border-red-500/30';
    if (status === 'CANCELLED') return 'bg-slate-500/15 text-slate-300 border-slate-500/30';
    return 'bg-yellow-500/15 text-yellow-300 border-yellow-500/30';
  };

  const previewSource = selectedImage
    ? imagePreview
    : form.imageUrl;

  return (
    <div className="min-h-screen bg-slate-950 text-white">
      <div className="mx-auto max-w-7xl px-4 py-10 sm:px-6 lg:px-8">

        <div className="mb-10 flex flex-col justify-between gap-5 sm:flex-row sm:items-center">
          <div>
            <p className="mb-2 text-sm font-semibold uppercase tracking-widest text-purple-400">
              Organizer Workspace
            </p>

            <h1 className="text-3xl font-bold sm:text-4xl">
              Welcome, {user?.name || 'Organizer'}!
            </h1>

            <p className="mt-2 text-slate-400">
              Manage your events and create memorable experiences.
            </p>
          </div>

          <button
            onClick={openCreateForm}
            className="rounded-xl bg-purple-600 px-6 py-3 font-semibold text-white transition hover:bg-purple-500"
          >
            + Create Event
          </button>
        </div>

        <div className="mb-8 grid gap-4 sm:grid-cols-2">
          <div className="rounded-2xl border border-white/10 bg-white/5 p-6">
            <p className="text-sm text-slate-400">Total Events</p>
            <p className="mt-2 text-3xl font-bold">{events.length}</p>
          </div>

          <div className="rounded-2xl border border-white/10 bg-white/5 p-6">
            <p className="text-sm text-slate-400">Organizer Account</p>
            <p className="mt-2 break-all text-lg font-semibold">
              {user?.email}
            </p>
          </div>
        </div>

        {error && (
          <div className="mb-6 rounded-xl border border-red-500/30 bg-red-500/10 p-4 text-red-300">
            {error}
          </div>
        )}

        {success && (
          <div className="mb-6 rounded-xl border border-green-500/30 bg-green-500/10 p-4 text-green-300">
            {success}
          </div>
        )}

        {showForm && (
          <div className="mb-10 rounded-2xl border border-purple-500/30 bg-slate-900 p-6 sm:p-8">

            <div className="mb-6 flex items-center justify-between gap-4">
              <h2 className="text-2xl font-bold">
                {editingId ? 'Edit Event' : 'Create New Event'}
              </h2>

              <button
                type="button"
                onClick={closeForm}
                className="text-slate-400 hover:text-white"
              >
                Close ✕
              </button>
            </div>

            <form onSubmit={handleSubmit} className="grid gap-5 sm:grid-cols-2">

              <div>
                <label className="mb-2 block text-sm text-slate-300">
                  Event Title *
                </label>
                <input
                  name="title"
                  value={form.title}
                  onChange={handleChange}
                  required
                  className="w-full rounded-xl border border-white/10 bg-slate-800 px-4 py-3 text-white"
                  placeholder="Enter event title"
                />
              </div>

              <div>
                <label className="mb-2 block text-sm text-slate-300">
                  Category *
                </label>
                <select
                  name="category"
                  value={form.category}
                  onChange={handleChange}
                  className="w-full rounded-xl border border-white/10 bg-slate-800 px-4 py-3 text-white"
                >
                  {['Music', 'Technology', 'Comedy', 'Sports', 'Arts', 'Business', 'Other'].map(category => (
                    <option key={category} value={category}>
                      {category}
                    </option>
                  ))}
                </select>
              </div>

              <div>
                <label className="mb-2 block text-sm text-slate-300">
                  City *
                </label>
                <input
                  name="city"
                  value={form.city}
                  onChange={handleChange}
                  required
                  className="w-full rounded-xl border border-white/10 bg-slate-800 px-4 py-3 text-white"
                  placeholder="Delhi"
                />
              </div>

              <div>
                <label className="mb-2 block text-sm text-slate-300">
                  Venue *
                </label>
                <input
                  name="venue"
                  value={form.venue}
                  onChange={handleChange}
                  required
                  className="w-full rounded-xl border border-white/10 bg-slate-800 px-4 py-3 text-white"
                  placeholder="Venue name"
                />
              </div>

              <div>
                <label className="mb-2 block text-sm text-slate-300">
                  Event Date & Time *
                </label>
                <input
                  type="datetime-local"
                  name="eventDate"
                  value={form.eventDate}
                  onChange={handleChange}
                  required
                  className="w-full rounded-xl border border-white/10 bg-slate-800 px-4 py-3 text-white"
                />
              </div>

              <div>
                <label className="mb-2 block text-sm text-slate-300">
                  Starting Price (₹) *
                </label>
                <input
                  type="number"
                  min="0"
                  step="0.01"
                  name="startingPrice"
                  value={form.startingPrice}
                  onChange={handleChange}
                  required
                  className="w-full rounded-xl border border-white/10 bg-slate-800 px-4 py-3 text-white"
                  placeholder="499"
                />
              </div>

              <div className="sm:col-span-2">
                <label className="mb-2 block text-sm text-slate-300">
                  Upload Event Image
                </label>
                <input
                  type="file"
                  accept="image/jpeg,image/png,image/webp"
                  onChange={handleImageChange}
                  className="w-full rounded-xl border border-white/10 bg-slate-800 px-4 py-3 text-sm text-white file:mr-4 file:rounded-lg file:border-0 file:bg-purple-600 file:px-4 file:py-2 file:font-semibold file:text-white hover:file:bg-purple-500"
                />
                <p className="mt-2 text-xs text-slate-400">
                  JPG, PNG or WebP. Maximum size: 5 MB.
                </p>
              </div>

              <div className="sm:col-span-2">
                <label className="mb-2 block text-sm text-slate-300">
                  Or Use Event Image URL
                </label>
                <input
                  type="url"
                  name="imageUrl"
                  value={form.imageUrl}
                  onChange={handleChange}
                  className="w-full rounded-xl border border-white/10 bg-slate-800 px-4 py-3 text-white"
                  placeholder="https://example.com/event-image.jpg"
                />
                <p className="mt-2 text-xs text-slate-400">
                  If you select a computer image, it will be used instead of this URL.
                </p>
              </div>

              {previewSource && (
                <div className="sm:col-span-2">
                  <p className="mb-2 text-sm font-semibold text-slate-300">
                    Image Preview
                  </p>
                  <img
                    src={previewSource}
                    alt="Event preview"
                    onError={(e) => {
                      e.currentTarget.style.display = 'none';
                    }}
                    className="h-52 w-full rounded-xl border border-white/10 object-cover sm:w-96"
                  />
                </div>
              )}

              <div className="sm:col-span-2">
                <label className="mb-2 block text-sm text-slate-300">
                  Description
                </label>
                <textarea
                  name="description"
                  value={form.description}
                  onChange={handleChange}
                  rows="4"
                  className="w-full rounded-xl border border-white/10 bg-slate-800 px-4 py-3 text-white"
                  placeholder="Describe your event..."
                />
              </div>

              <div className="sm:col-span-2 flex items-center gap-3">
                <input
                  type="checkbox"
                  id="featured"
                  name="featured"
                  checked={form.featured}
                  onChange={handleChange}
                />
                <label htmlFor="featured" className="text-sm text-slate-300">
                  Mark as featured
                </label>
              </div>

              <div className="flex flex-wrap gap-3 sm:col-span-2">
                <button
                  type="submit"
                  disabled={saving}
                  className="rounded-xl bg-purple-600 px-7 py-3 font-semibold hover:bg-purple-500 disabled:opacity-50"
                >
                  {saving
                    ? 'Saving...'
                    : editingId
                      ? 'Update Event'
                      : 'Create Event'}
                </button>

                <button
                  type="button"
                  onClick={closeForm}
                  disabled={saving}
                  className="rounded-xl border border-white/20 px-7 py-3 text-slate-300 hover:bg-white/5 disabled:opacity-50"
                >
                  Cancel
                </button>
              </div>

            </form>
          </div>
        )}

        <section className="mb-10 rounded-2xl border border-white/10 bg-white/5 p-6">
          <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="text-2xl font-bold">My Requests</h2>
              <p className="mt-1 text-sm text-slate-400">
                Track create-event and delete-event decisions from Admin.
              </p>
            </div>
            <button
              onClick={loadMyRequests}
              disabled={requestsLoading}
              className="rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold hover:bg-indigo-500 disabled:opacity-50"
            >
              {requestsLoading ? 'Refreshing...' : 'Refresh Requests'}
            </button>
          </div>

          {requestsError && (
            <p className="mb-4 rounded-lg border border-red-500/30 bg-red-500/10 p-3 text-sm text-red-300">
              {requestsError}
            </p>
          )}

          {requestsLoading && myRequests.length === 0 ? (
            <p className="text-slate-400">Loading requests...</p>
          ) : myRequests.length === 0 ? (
            <p className="rounded-xl border border-dashed border-white/15 p-6 text-center text-slate-400">
              Abhi koi event request nahi hai.
            </p>
          ) : (
            <div className="grid gap-4 md:grid-cols-2">
              {myRequests.map((request) => (
                <div key={request.requestId} className="rounded-xl border border-white/10 bg-slate-900 p-5">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <p className="text-xs font-semibold uppercase tracking-wider text-purple-300">
                        {request.requestType === 'CREATE_EVENT' ? 'Create Event Request' : 'Delete Event Request'}
                      </p>
                      <h3 className="mt-1 text-lg font-bold">{request.eventTitle || 'Event'}</h3>
                    </div>
                    <span className={`rounded-full border px-3 py-1 text-xs font-bold ${requestStatusClass(request.status)}`}>
                      {request.status}
                    </span>
                  </div>
                  <div className="mt-3 space-y-1 text-sm text-slate-400">
                    <p>Request ID: {request.requestId}</p>
                    <p>Submitted: {request.requestedAt ? new Date(request.requestedAt).toLocaleString() : 'Not available'}</p>
                    {request.reviewedAt && <p>Reviewed: {new Date(request.reviewedAt).toLocaleString()}</p>}
                    {request.adminComment && <p className="pt-1 text-slate-300">Admin note: {request.adminComment}</p>}
                  </div>
                </div>
              ))}
            </div>
          )}
        </section>

        <div className="mb-6 flex items-center justify-between">
          <h2 className="text-2xl font-bold">My Events</h2>
          <button
            onClick={loadEvents}
            className="text-sm text-purple-400 hover:text-purple-300"
          >
            Refresh
          </button>
        </div>

        {loading ? (
          <p className="py-12 text-center text-slate-400">
            Loading your events...
          </p>
        ) : events.length === 0 ? (
          <div className="rounded-2xl border border-dashed border-white/20 py-16 text-center">
            <h3 className="text-xl font-semibold">No events yet</h3>
            <p className="mt-2 text-slate-400">
              Create your first event to get started.
            </p>
            <button
              onClick={openCreateForm}
              className="mt-6 rounded-xl bg-purple-600 px-6 py-3 font-semibold hover:bg-purple-500"
            >
              Create Your First Event
            </button>
          </div>
        ) : (
          <div className="grid gap-6 md:grid-cols-2 lg:grid-cols-3">
            {events.map(event => (
              <div
                key={event.id}
                className="overflow-hidden rounded-2xl border border-white/10 bg-white/5"
              >
                {event.image ? (
                  <>
                    <img
                      src={event.image}
                      alt={event.title}
                      onError={(e) => {
                        e.currentTarget.classList.add('hidden');
                        e.currentTarget.nextElementSibling?.classList.remove('hidden');
                      }}
                      className="h-48 w-full object-cover"
                    />
                    <div className="hidden h-48 items-center justify-center bg-gradient-to-br from-purple-900 to-slate-800 text-4xl">
                      🎟️
                    </div>
                  </>
                ) : (
                  <div className="flex h-48 items-center justify-center bg-gradient-to-br from-purple-900 to-slate-800 text-4xl">
                    🎟️
                  </div>
                )}

                <div className="p-5">
                  <p className="text-xs font-semibold uppercase tracking-wider text-purple-400">
                    {event.category}
                  </p>
                  <span className={`mt-2 inline-flex rounded-full border px-3 py-1 text-xs font-bold ${requestStatusClass(event.status === 'APPROVED' ? 'ACCEPTED' : event.status || 'PENDING')}`}>
                    {event.status === 'APPROVED' ? 'ACCEPTED' : event.status || 'PENDING'}
                  </span>

                  <h3 className="mt-2 text-xl font-bold">
                    {event.title}
                  </h3>

                  <p className="mt-2 text-sm text-slate-400">
                    📍 {event.location}, {event.city}
                  </p>

                  <p className="mt-1 text-sm text-slate-400">
                    📅 {event.date
                      ? new Date(event.date).toLocaleString()
                      : 'Date not set'}
                  </p>

                  <p className="mt-3 font-semibold">
                    Starting at ₹{event.price}
                  </p>

                  <div className="mt-5 flex gap-3">
                    <button
                      onClick={() => openEditForm(event)}
                      disabled={deletingId !== null}
                      className="flex-1 rounded-xl border border-purple-500/50 px-4 py-2.5 font-semibold text-purple-300 hover:bg-purple-500/10 disabled:opacity-50"
                    >
                      Edit Event
                    </button>

                    <button
                      onClick={() => handleDelete(event)}
                      disabled={deletingId !== null}
                      className="flex-1 rounded-xl border border-red-500/50 px-4 py-2.5 font-semibold text-red-300 hover:bg-red-500/10 disabled:opacity-50"
                    >
                      {deletingId === event.id ? 'Sending...' : 'Request Delete'}
                    </button>
                  </div>
                </div>
              </div>
            ))}
          </div>
        )}

      </div>
    </div>
  );
};

export default OrganizerDashboardPage;
