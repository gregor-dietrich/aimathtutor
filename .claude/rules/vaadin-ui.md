---
description: "Use when writing, modifying, or reviewing Vaadin views, layouts or components. Covers routing, the admin view base, async loading and the shared components. The Vaadin rules that hold everywhere stay in AGENTS.md."
paths:
  - "src/main/java/de/vptr/aimathtutor/view/**"
  - "src/main/java/de/vptr/aimathtutor/component/**"
---

# Vaadin UI

`AGENTS.md` ("Coding Conventions" and "Critical Anti-Patterns") holds the
Vaadin rules that apply everywhere: theme-neutral styling (`--vaadin-*`
properties, `AppStyles`, neutral variants), transient injects, UI threading
through `AsyncDataLoader`, `detachEvent.getUI()`, the synchronous
`LoginView`, `CommentsPanel` and the `MathWorkspaceView` staleness checks.
This file adds how views are built here.

- **Routing:** `@Route(value = "...", layout = MainLayout.class)` for user
  views, `layout = AdminMainLayout.class` for admin views. The layouts
  enforce authentication; views add no security annotations.
- **Admin views** extend `AbstractAdminView`; a search button's call runs
  through its `loadSearch`, and a dialog's required name field comes from its
  `createNameField`. A view starts its page's data loads in `loadData()`, which
  the base class calls after every navigation, also one that reuses the
  instance, and never in `onAttach`: the router does not attach a reused
  instance again.
- **An admin list keeps its applied filter.** Every control that loads the
  list reads all filter fields and applies them together; an unreadable field
  or reversed dates (`AdminFilterUtil`) load nothing. A reload after a write
  uses the filter applied last, not what was typed since. The result of an
  earlier load never replaces a later one: `loadSearch` sees to it for a
  search, and every other load of the list wraps its callback in
  `AbstractAdminView.ifLatest`. A list that a limit can cut shows a
  `CutListNote`.
- **A user view whose `beforeEnter` builds its page on every navigation**
  (`LessonsView`, `UserSettingsView`) implements `AfterNavigationObserver` and
  starts its page's load in `afterNavigation`, for the same reason; its
  `buildUi()` first removes what the earlier navigation built. A view that
  builds its page once (`MathWorkspaceView`) keeps its `onAttach` work.
- **User messages** go through `NotificationUtil` (`showSuccess`,
  `showError`, `showWarning`, `showInfo`), not `Notification.show`.
- **A write that runs on the UI thread** goes through
  `ServiceRejectionUtil.runWrite` (`callWrite` when it returns a result),
  which shows a service rejection, a permission refusal or an unexpected
  failure; the view catches none of them itself. A view that must tell one
  rejection from another notes it inside the write and rethrows it, as
  `CommentsPanel.runWrite` does for `AppConstants.COMMENT_UNAVAILABLE_MESSAGE`;
  the comments panel's writes, `CommentForm`'s post included, go through that
  wrapper. An admin dialog's binder is written with
  `AbstractAdminView.writeForm` before the write. A write that runs through
  `AsyncDataLoader` is handled there instead. `ExerciseWorkspaceView`'s session
  writes keep their own handling, which the shared one would change: a session
  that cannot start returns to the lessons, and a hint shows even when
  recording it fails.
- **Reuse components** before adding one: `component/button/`,
  `component/dialog/` (`FormDialog`, `ConfirmationDialog`),
  `component/layout/` (search and filter layouts, `CommentsPanel`,
  `AiChatPanel`), `component/dashboard/`, `DifficultyBadge` and
  `GlassAccentBar`, and the navigation pieces (`NavigationTabs`,
  `AdminNavigationTabs`, `TopBar`). Shared styling reuses the classes named
  in `AppStyles`.
- **Admin views offer only what the caller's ceiling allows**
  (`AbstractAdminView.callerPermissions()`): rows whose rank grants beyond
  it get disabled edit/delete and no click-to-edit, rank choices beyond it
  are filtered out, and permission checkboxes the caller lacks are
  disabled. This is UX only; the services keep every check. The views gate
  on the ceiling alone, not on the caller's add, edit or delete permissions,
  which the services refuse. A save re-reads the caller's rank with
  `refreshCallerRank()` on the UI thread, since it reads the `VaadinSession`.
