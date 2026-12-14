- **Security:** a sign-in that carries no user name (an OIDC token without
  `preferred_username`, an unknown principal type) is refused with 403 instead
  of working in the default namespace as the system. Anonymous requests are unchanged.
