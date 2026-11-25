# Request-owned pedestrian delivery preparation

Each settlement's logistics adapter retains one preparation per delivery request
and declared navigation profile. The key includes the requester, delivery ID,
route and material kind or exact item; a changing remaining quantity is not a
new route. Different settlements retain independent preparations.

The request enumerates actual source accounts and permitted receiving endpoints,
then prepares the cargo leg using the existing bounded route candidate selector.
Its scope contains endpoint passages and the actual navigation profile. It does
not contain a particular courier's departure pose, authority, pocket or claim.
Source contact and receiving contact alternatives are explored cooperatively;
a pending route does not turn into a negative result or pin the first courier.

Once a cargo leg is ready, the same preparation matches currently available
permitted workers by their actual approach to the pickup. This phase uses each
worker's real departure permissions and body. Changing the worker pool replaces
only approach selection; a missing worker is not a failed cargo leg. If all
available workers conclusively cannot reach a pickup, transfer alternatives
continue. New geometry revalidates the cargo leg before a match is accepted.

Only a match constructs the existing activity request and material/equipment
manifest. The completed-result lane rechecks the current worker, remaining
request and actual source. Resident authority, stock and logistics owners retain
their existing admission, exclusive custody and physical-effect checks. A
prepared path is neither stock nor an appointment.

After an actual admission, current logistics jobs reduce the uncovered request.
A residual quantity can use the shared preparation with another worker; completed
or withdrawn requests and removed profiles release their route subscriptions.
No planning cursor is moved from one resident to another. An owner reply or route
completion resumes the existing Pekko preparation lane; no new executor or queue
is introduced. Request preparation and running trips both receive service.

This changes volatile calculation state only. Save formats, recipe costs,
nutrition, resource production and trade consent are unchanged. The sustained
regional food balance and completed trade require connected runtime evidence;
focused route-selection checks alone do not establish them.
