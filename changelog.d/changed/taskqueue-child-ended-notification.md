- **taskqueue:** **a parent task is woken by every sub-task that ends, not only by the last.** The store leaves
  `TaskNotification.childEnded` in the parent's mailbox in the same step that makes the child terminal. A worker
  that parks on its children must check them when it is woken and park again while some still run.
